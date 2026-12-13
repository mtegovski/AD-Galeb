// Checking tickets without a connection (docs/online-booking.md §11). The phone can tell a genuine
// ticket from a forged one with the public keys, nothing more: not its run or date, not whether it
// was used, voided or refunded. Those scans wait in a queue on the phone until there's a
// connection, and the server judges them as of when they were made. A departure's ticket list,
// fetched while online, adds which tickets are on it and whether they were used or voided.

const TOKEN = /^G1\.[A-Za-z0-9_-]{22}\.[A-Za-z0-9_-]{86}$/;

function fromBase64Url(text) {
  const base64 = text.replace(/-/g, '+').replace(/_/g, '/');
  const binary = atob(base64 + '='.repeat((4 - (base64.length % 4)) % 4));
  return Uint8Array.from(binary, char => char.charCodeAt(0));
}

function toBase64Url(bytes) {
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/** Whether the code looks like a QR token at all (a typed ticket number doesn't) */
export function isToken(code) {
  return code.startsWith('G1.');
}

/**
 * The page's public keys (base64 X.509 SubjectPublicKeyInfo, space-separated) for WebCrypto, or
 * null when this browser can't check Ed25519 signatures.
 */
export async function importKeys(spaceSeparated, subtle = globalThis.crypto?.subtle) {
  const keys = (spaceSeparated ?? '').split(/\s+/).filter(Boolean);
  if (!subtle || keys.length === 0) return null;
  try {
    return await Promise.all(keys.map(key => subtle.importKey(
      'spki', Uint8Array.from(atob(key), char => char.charCodeAt(0)), { name: 'Ed25519' }, false, ['verify'])));
  } catch {
    return null;
  }
}

/**
 * Whether the token was signed with one of the keys: the same rules as the server's
 * TicketTokenSigner, including the one canonical spelling of each part.
 */
export async function isGenuine(token, keys, subtle = globalThis.crypto?.subtle) {
  if (!TOKEN.test(token)) return false;
  const [, idPart, signaturePart] = token.split('.');
  let id;
  let signature;
  try {
    id = fromBase64Url(idPart);
    signature = fromBase64Url(signaturePart);
  } catch {
    return false;
  }
  if (toBase64Url(id) !== idPart || toBase64Url(signature) !== signaturePart) return false;
  const signed = new TextEncoder().encode(`G1.${idPart}`);
  for (const key of keys) {
    try {
      if (await subtle.verify({ name: 'Ed25519' }, key, signature, signed)) return true;
    } catch {
      // A key this browser can't use: try the next
    }
  }
  return false;
}

/**
 * Scans waiting for a connection, kept per signed-in user (a scan is recorded under whoever sends
 * it) in localStorage, so a reload or a closed tab loses none.
 */
export class ScanQueue {
  constructor(user, storage = globalThis.localStorage) {
    this.key = `galeb.staff.queue.${user}`;
    this.storage = storage;
  }

  items() {
    try {
      const items = JSON.parse(this.storage.getItem(this.key) ?? '[]');
      return Array.isArray(items) ? items : [];
    } catch {
      return [];
    }
  }

  get size() {
    return this.items().length;
  }

  /** The scan of this ticket waiting for the same departure, if there is one */
  find(token, run, date) {
    return this.items().find(item => item.token === token && item.run === run && item.date === date);
  }

  add(item) {
    this.save([...this.items(), item]);
  }

  /** Removes a sent scan: the token is a key to the ticket's page, so it isn't kept longer */
  remove(scanId) {
    this.save(this.items().filter(item => item.scanId !== scanId));
  }

  save(items) {
    if (items.length === 0) this.storage.removeItem(this.key);
    else this.storage.setItem(this.key, JSON.stringify(items));
  }
}

/**
 * A QR code's key in the departure's list: SHA-256 of its ticket id part, the first 16 bytes in
 * base64url (the server's OfflineLists.key).
 */
export async function listKey(token, subtle = globalThis.crypto?.subtle) {
  const idPart = token.split('.')[1] ?? '';
  const hash = new Uint8Array(await subtle.digest('SHA-256', new TextEncoder().encode(idPart)));
  return toBase64Url(hash.slice(0, 16));
}

const LISTS_PREFIX = 'galeb.staff.lists.';

/**
 * The departures' ticket lists kept for checking without a connection, per signed-in user: for
 * each, when it was fetched, whether it can still grow, and each ticket's key and state (OPEN,
 * USED, VOID). No names or ticket numbers.
 */
export class OfflineLists {
  constructor(user, storage = globalThis.localStorage) {
    this.key = `${LISTS_PREFIX}${user}`;
    this.storage = storage;
  }

  all() {
    try {
      const lists = JSON.parse(this.storage.getItem(this.key) ?? '{}');
      return lists && typeof lists === 'object' && !Array.isArray(lists) ? lists : {};
    } catch {
      return {};
    }
  }

  /** The list of a run on a date, or undefined */
  get(date, run) {
    return this.all()[`${date}|${run}`];
  }

  /** Keeps a list as the server sent it */
  put(list) {
    const lists = this.all();
    lists[`${list.date}|${list.run}`] = list;
    this.save(lists);
  }

  /** A ticket used through this phone: a later offline scan of it is then refused */
  markUsed(date, run, ticketKey) {
    const lists = this.all();
    const list = lists[`${date}|${run}`];
    if (list?.tickets?.[ticketKey] !== 'OPEN') return;
    list.tickets[ticketKey] = 'USED';
    this.save(lists);
  }

  /** Drops the lists of other days: they can't be scanned any more */
  keepDates(dates) {
    const lists = this.all();
    for (const id of Object.keys(lists)) {
      if (!dates.includes(id.split('|')[0])) delete lists[id];
    }
    this.save(lists);
  }

  /** Drops the lists every other user left on this phone */
  dropOthers() {
    const others = [];
    for (let i = 0; i < (this.storage.length ?? 0); i++) {
      const key = this.storage.key(i);
      if (key?.startsWith(LISTS_PREFIX) && key !== this.key) others.push(key);
    }
    others.forEach(key => this.storage.removeItem(key));
  }

  clear() {
    this.storage.removeItem(this.key);
  }

  save(lists) {
    if (Object.keys(lists).length === 0) this.storage.removeItem(this.key);
    else this.storage.setItem(this.key, JSON.stringify(lists));
  }
}
