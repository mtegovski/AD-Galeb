// Checking tickets without a connection (docs/online-booking.md §11). The phone can tell a genuine
// ticket from a forged one with the public keys, nothing more: not its run or date, not whether it
// was used, voided or refunded. Those scans wait in a queue on the phone until there's a
// connection, and the server judges them as of when they were made.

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
