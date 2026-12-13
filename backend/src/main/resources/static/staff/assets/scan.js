// The scanner page: reads QR codes with the camera (qr-scanner uses the phone's BarcodeDetector
// where it has one and its own decoder elsewhere, e.g. on iPhones), or takes a typed ticket number,
// and shows the server's verdict over the whole screen. Without a connection it checks the QR
// code's signature on the phone and queues the scan until it can be recorded (offline.js).
import QrScanner from './vendor/qr-scanner/1.4.2/qr-scanner.min.js';
import { importKeys, isGenuine, isToken, listKey, OfflineLists, ScanQueue } from './offline.js';

const page = document.getElementById('main');
const runSelect = document.getElementById('run');
const video = document.getElementById('video');
const viewport = document.getElementById('viewport');
const cameraStart = document.getElementById('camera-start');
const cameraStop = document.getElementById('camera-stop');
const cameraStatus = document.getElementById('camera-status');
const manual = document.getElementById('manual');
const ticketNo = document.getElementById('ticket-no');
const manualSubmit = document.getElementById('manual-submit');
const recent = document.getElementById('recent');
const recentEmpty = document.getElementById('recent-empty');
const verdict = document.getElementById('verdict');
const queueBox = document.getElementById('queue');
const queueText = document.getElementById('queue-text');
const queueSend = document.getElementById('queue-send');
const listStatus = document.getElementById('list-status');

const RUN_KEY = 'galeb.staff.run';
/** A valid ticket's verdict clears itself after this long; refusals wait for a tap */
const VALID_SHOWN_MS = 2500;
/** The camera keeps seeing the same code: ignore it for this long after a verdict */
const SAME_CODE_PAUSE_MS = 5000;
const RECENT_SHOWN = 8;
/** A weak signal can leave a request hanging: after this long the scan is treated as offline */
const REQUEST_TIMEOUT_MS = 6000;
/** While scans wait, try sending them this often (also as soon as the phone says it's online) */
const RETRY_MS = 30000;
/** The picked departure's ticket list is fetched again this often while online */
const LIST_REFRESH_MS = 5 * 60000;

const TYPES = { adult: 'возрасен', student: 'студент', child: 'дете' };
const FARES = { one_way: 'во еден правец', return: 'повратен' };

let scanner = null;
let busy = false;
let lastCode = null;
let lastCodeAt = 0;
let dismissTimer = 0;
let focusBefore = null;
/** The last request failed for want of a connection */
let offline = false;
let flushing = false;
/** Recent-list rows of queued scans, to update when the server has judged them */
const waitingRows = new Map();

const queue = new ScanQueue(page.dataset.user || 'staff');
const lists = new OfflineLists(page.dataset.user || 'staff');
// Imported now, while the page has just loaded: ready for when the signal goes
const keysReady = importKeys(page.dataset.ticketKeys);

// The departure picked last time in this tab, if it's still on offer (pages reload during a shift)
const remembered = sessionStorage.getItem(RUN_KEY);
if (remembered && [...runSelect.options].some(option => option.value === remembered)) {
  runSelect.value = remembered;
}
runSelect.addEventListener('change', () => {
  sessionStorage.setItem(RUN_KEY, runSelect.value);
  showListStatus();
  fetchList();
});

// ---- The departure's ticket list, for checking without a connection ----

/** A list's time, as the driver's clock shows it */
const LIST_TIME = new Intl.DateTimeFormat('mk-MK', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZone: 'Europe/Skopje' });

/** Only the days this page can scan; nobody else's lists */
function tidyLists() {
  const today = page.dataset.today;
  const yesterday = new Date(`${today}T12:00:00Z`);
  yesterday.setUTCDate(yesterday.getUTCDate() - 1);
  lists.keepDates([today, yesterday.toISOString().slice(0, 10)]);
  lists.dropOthers();
}

async function fetchList() {
  const [date, run] = runSelect.value.split('|');
  try {
    const url = `${page.dataset.listUrl}?run=${encodeURIComponent(run)}&date=${encodeURIComponent(date)}`;
    const response = await fetch(url, {
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
      signal: timeoutSignal(REQUEST_TIMEOUT_MS),
    });
    if (!response.ok) return;
    const list = await response.json();
    lists.put(list);
    // Scans still waiting here count as used, whatever the server knew when it made the list
    for (const item of queue.items()) {
      if (item.date === list.date && item.run === list.run) lists.markUsed(item.date, item.run, await listKey(item.token));
    }
  } catch {
    // No connection: the list from before stays, with its time
  } finally {
    showListStatus();
  }
}

function showListStatus() {
  const [date, run] = runSelect.value.split('|');
  const list = lists.get(date, run);
  if (!list) {
    listStatus.textContent = 'Список за проверка без интернет: сè уште не е преземен.';
  } else if (!list.listed) {
    listStatus.textContent = 'Кон Охрид нема список: без интернет се проверува само дали билетот е вистински.';
  } else {
    const count = Object.keys(list.tickets).length;
    listStatus.textContent = `Список за проверка без интернет: ${count} ${count === 1 ? 'билет' : 'билети'}, `
      + `преземен во ${LIST_TIME.format(new Date(list.at))}.`;
  }
}

// ---- Camera ----

async function startCamera() {
  cameraStatus.textContent = 'Се вклучува камерата…';
  try {
    if (!scanner) {
      scanner = new QrScanner(video, result => onCode(result.data), {
        preferredCamera: 'environment',
        maxScansPerSecond: 5,
        highlightScanRegion: true,
        returnDetailedScanResult: true,
      });
    }
    viewport.hidden = false;
    await scanner.start();
    cameraStart.hidden = true;
    cameraStop.hidden = false;
    cameraStatus.textContent = 'Насочете ја камерата кон QR-кодот.';
  } catch (error) {
    viewport.hidden = true;
    cameraStatus.textContent = 'Камерата не може да се вклучи (дозволете пристап во прелистувачот). '
      + 'Внесете го бројот на билетот рачно.';
  }
}

function stopCamera() {
  scanner?.stop();
  viewport.hidden = true;
  cameraStart.hidden = false;
  cameraStop.hidden = true;
  cameraStatus.textContent = '';
}

cameraStart.addEventListener('click', startCamera);
cameraStop.addEventListener('click', stopCamera);

// Turn the camera on by itself once the phone has allowed it before
navigator.permissions?.query({ name: 'camera' })
  .then(status => { if (status.state === 'granted') startCamera(); })
  .catch(() => {});

// A page left open from yesterday offers yesterday's departures: open it afresh on return
const SKOPJE_DAY = new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Skopje' });
document.addEventListener('visibilitychange', () => {
  // Not without a connection: the reload would leave a blank page (the queued scans are kept either way)
  if (!document.hidden && SKOPJE_DAY.format(new Date()) !== page.dataset.today && !offline && navigator.onLine) {
    window.location.reload();
  }
});

// Without a connection the page can't reload for a new day: say so, as its departures are old
const stale = document.getElementById('stale');
function showStale() {
  stale.hidden = SKOPJE_DAY.format(new Date()) === page.dataset.today;
}
document.addEventListener('visibilitychange', () => { if (!document.hidden) showStale(); });
setInterval(showStale, 60000);

// Don't keep the camera running in a hidden tab; pick up again on return
document.addEventListener('visibilitychange', () => {
  if (!scanner || cameraStart.hidden === false) return;
  if (document.hidden) scanner.stop(); else scanner.start().catch(() => stopCamera());
});

function onCode(code) {
  const now = Date.now();
  if (busy || !verdict.hidden || (code === lastCode && now - lastCodeAt < SAME_CODE_PAUSE_MS)) return;
  lastCode = code;
  lastCodeAt = now;
  check(code);
}

// ---- Typed ticket number ----

manual.addEventListener('submit', event => {
  event.preventDefault();
  const code = ticketNo.value.trim();
  if (!code || busy) return;
  check(code);
});

// ---- Checking a ticket ----

/** Sends one scan; throws Offline when there's no connection (or only the proxy answers) */
class Offline extends Error {}

/** A signal that aborts after the timeout (older browsers lack AbortSignal.timeout) */
function timeoutSignal(ms) {
  if (typeof AbortSignal.timeout === 'function') return AbortSignal.timeout(ms);
  const controller = new AbortController();
  setTimeout(() => controller.abort(), ms);
  return controller.signal;
}

/** A random UUID (older browsers lack crypto.randomUUID) */
function newScanId() {
  if (typeof crypto.randomUUID === 'function') return crypto.randomUUID();
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = [...bytes].map(byte => byte.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

async function send(scan) {
  const signal = timeoutSignal(REQUEST_TIMEOUT_MS);
  let response;
  try {
    response = await fetch(page.dataset.scanUrl, {
      method: 'POST',
      credentials: 'same-origin',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json',
        [page.dataset.csrfHeader]: page.dataset.csrfToken,
      },
      body: JSON.stringify(scan),
      signal,
    });
  } catch {
    throw new Offline();
  }
  if ([502, 503, 504].includes(response.status)) throw new Offline();
  return response;
}

async function check(code) {
  const [date, run] = runSelect.value.split('|');
  showStale();
  busy = true;
  manualSubmit.disabled = true;
  manualSubmit.textContent = 'Се проверува…';
  try {
    // Scanned again after an offline scan: that queued scan is sent, not a second one, or it
    // would later look like a second use of the ticket. The id stays with a scan sent again later.
    const queued = queue.find(code, run, date);
    const scan = queued ?? { token: code, run, date, scanId: newScanId() };
    let response;
    try {
      response = await send(scan);
    } catch (error) {
      if (!(error instanceof Offline)) throw error;
      offline = true;
      if (queued) {
        fillVerdict('unchecked', 'Чека врска', 'Овој билет е веќе скениран без интернет. Ќе се запише и провери кога ќе има врска.');
        clearPassenger();
        openVerdict(false);
        return;
      }
      await checkOffline(scan);
      return;
    }
    offline = false;
    if (response.status === 401 || response.status === 403) {
      showNotice('Одјавени сте', 'Сесијата истече. Најавете се повторно и продолжете со скенирање.', signInAgain);
      return;
    }
    const body = await response.json().catch(() => null);
    if (!response.ok) {
      const reason = body?.error === 'DATE_NOT_ALLOWED'
        ? 'Денот на поаѓањето помина. Отворете го скенерот повторно и изберете поаѓање.'
        : 'Серверот не ја прифати проверката. Обидете се повторно.';
      showNotice('Не е проверено', reason);
      return;
    }
    if (queued) {
      settle(queued, body.result === 'VALID' ? 'Запишан' : `Одбиен подоцна: ${words(body)[0]}`,
        body.result === 'VALID' ? 'ok' : 'no', body.name ? `${body.name} (${body.ticketNo})` : '');
      showQueue();
    }
    show(body);
    if (body.result !== 'INVALID') ticketNo.value = '';
    if (body.result === 'VALID' && isToken(code)) lists.markUsed(date, run, await listKey(code));
    flush();
  } catch {
    showNotice('Не е проверено', 'Нешто не успеа на телефонот. Скенирајте повторно.');
  } finally {
    busy = false;
    manualSubmit.disabled = false;
    manualSubmit.textContent = 'Провери';
  }
}

// ---- Without a connection ----

async function checkOffline(scan) {
  if (!isToken(scan.token)) {
    showNotice('Нема врска', 'Бројот на билетот не може да се провери без интернет. Скенирајте го QR-кодот, '
      + 'или проверете повторно кога ќе има врска.');
    return;
  }
  const keys = await keysReady;
  if (!keys) {
    showNotice('Нема врска', 'Овој телефон не може да провери билет без интернет. Проверете повторно кога ќе има врска.');
    return;
  }
  if (!(await isGenuine(scan.token, keys))) {
    show({ result: 'INVALID' });
    return;
  }
  const list = lists.get(scan.date, scan.run);
  const ticketKey = await listKey(scan.token);
  let word = 'Вистински билет';
  let reason = 'Нема интернет: не е проверено дали е за ова поаѓање, дали е веќе искористен или откажан. '
    + 'Ќе се запише и провери кога ќе има врска.';
  if (list?.listed) {
    const state = list.tickets[ticketKey];
    const asOf = `списокот од ${LIST_TIME.format(new Date(list.at))}`;
    // What the list is sure of: the passenger doesn't board on it
    const refusals = {
      VOID: ['Поништен', `Билетот е откажан или парите се вратени (${asOf}).`],
      USED: ['Веќе искористен', `Билетот е веќе искористен за ова поаѓање (${asOf}).`],
      MISSING: ['Не за овој автобус', 'Билетот е вистински, но не е за ова поаѓање. '
        + 'Проверете го датумот и поаѓањето на билетот.'],
    };
    const refusal = refusals[state ?? (list.complete ? 'MISSING' : '')];
    if (refusal) {
      refuseOffline(...refusal);
      return;
    }
    if (state === 'OPEN') {
      word = 'На списокот';
      reason = `Нема интернет. Билетот е на ${asOf} за ова поаѓање. Не е проверено дали оттогаш е искористен `
        + 'на друг телефон или откажан. Ќе се запише кога ќе има врска.';
    } else {
      word = 'Не е на списокот';
      reason = `Нема интернет. Билетот е вистински, но не е на ${asOf}: можеби е купен подоцна, или е за друго `
        + 'поаѓање. Проверете го датумот и поаѓањето на билетот. Ќе се запише кога ќе има врска.';
    }
  }
  queue.add({ ...scan, scannedAt: new Date().toISOString() });
  lists.markUsed(scan.date, scan.run, ticketKey);
  fillVerdict('unchecked', word, reason);
  clearPassenger();
  navigator.vibrate?.([80, 60, 80]);
  waitingRows.set(scan.scanId, addRecent('Чека врска', 'wait', 'вистински билет, непроверен'));
  showQueue();
  openVerdict(false);
}

/** A refusal the phone's list is sure of: nothing is queued, as the passenger doesn't board */
function refuseOffline(word, reason) {
  fillVerdict('refused', word, reason);
  clearPassenger();
  navigator.vibrate?.([200, 100, 200]);
  addRecent(word, 'no', 'без интернет, според списокот');
  openVerdict(false);
}

/** Sends the queued scans, oldest first, until one fails for want of a connection */
async function flush() {
  if (flushing || queue.size === 0) {
    showQueue();
    return;
  }
  flushing = true;
  queueSend.disabled = true;
  queueSend.textContent = 'Се испраќа…';
  try {
    for (const item of queue.items()) {
      let response;
      try {
        response = await send(item);
      } catch {
        offline = true;
        return;
      }
      offline = false;
      if (response.status === 401 || response.status === 403) {
        queueText.textContent = `${waitingText(queue.size)}. Најавете се повторно за да се испратат.`;
        return;
      }
      const body = await response.json().catch(() => null);
      if (response.ok && !body) {
        return; // Cut off mid-answer: try again later (the same scan id makes that safe)
      }
      if (response.ok) {
        const [word] = words(body);
        settle(item, body.result === 'VALID' ? 'Запишан' : `Одбиен подоцна: ${word}`, body.result === 'VALID' ? 'ok' : 'no',
          body.name ? `${body.name} (${body.ticketNo})` : '');
      } else if (response.status >= 500 || response.status === 429) {
        return; // The server's trouble, or too many at once: try again later
      } else {
        // Too old to record (DATE_NOT_ALLOWED) or not a scan the server takes: kept no longer
        settle(item, 'Не е запишан', 'no', body?.error === 'DATE_NOT_ALLOWED' ? 'скенирањето е премногу старо' : '');
      }
    }
  } finally {
    flushing = false;
    queueSend.disabled = false;
    queueSend.textContent = 'Испрати сега';
    showQueue();
  }
}

function settle(item, word, kind, who) {
  queue.remove(item.scanId);
  const row = waitingRows.get(item.scanId);
  waitingRows.delete(item.scanId);
  if (row) {
    row.querySelector('.what').textContent = word;
    row.querySelector('.what').className = `what ${kind}`;
    if (who) row.querySelector('.who').textContent = who;
  } else {
    addRecent(word, kind, who);
  }
}

function waitingText(count) {
  return count === 1 ? '1 скенирање чека интернет' : `${count} скенирања чекаат интернет`;
}

function showQueue() {
  const count = queue.size;
  queueBox.hidden = count === 0;
  if (count > 0 && !flushing) queueText.textContent = `${waitingText(count)}. Се испраќаат сами кога ќе има врска.`;
}

queueSend.addEventListener('click', flush);
window.addEventListener('online', () => {
  flush();
  fetchList();
});
setInterval(() => { if (!document.hidden) fetchList(); }, LIST_REFRESH_MS);
document.addEventListener('visibilitychange', () => { if (!document.hidden) fetchList(); });
// Signing out leaves no list behind (scans still waiting stay, to be sent at the next sign-in)
document.querySelector('form[action$="/staff/logout"]')?.addEventListener('submit', () => lists.clear());
tidyLists();
showListStatus();
fetchList();
setInterval(() => { if (queue.size > 0) flush(); }, RETRY_MS);
flush();

function signInAgain() {
  // Opening the page again leads through the sign-in and back here
  window.location.assign(window.location.pathname);
}

// ---- The verdict ----

// The server sends North Macedonia's local dates and times; formatted as such (UTC here, so nothing shifts)
const DAY = new Intl.DateTimeFormat('mk-MK', { day: '2-digit', month: '2-digit', timeZone: 'UTC' });
const TIME = new Intl.DateTimeFormat('mk-MK', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23', timeZone: 'UTC' });
const dateText = iso => (iso ? DAY.format(new Date(`${iso.slice(0, 10)}T00:00:00Z`)) : '');
const timeText = iso => (iso ? TIME.format(new Date(`${iso.slice(0, 19)}Z`)) : '');

/** The big word and the line under it, per result */
function words(result) {
  switch (result.result) {
    case 'VALID':
      return ['Важи', result.leg === 'return' ? 'Повратен дел' : 'Поаѓање'];
    case 'ALREADY_USED':
      return ['Веќе искористен',
        `На ${result.usedRun ?? ''} ${dateText(result.usedDate)} во ${timeText(result.usedAt)}`.trim()];
    case 'WRONG_RUN':
      if (result.leg === 'return') return ['Не за овој автобус', 'Повратокот не важи на оваа линија.'];
      if (result.fare === 'one_way' && result.bookedRun) {
        return ['Не за овој автобус', `Билет во еден правец, за ${result.bookedRun} ${dateText(result.bookedDate)}`];
      }
      return ['Не за овој автобус', `Билетот е за ${result.bookedRun ?? 'друго поаѓање'} ${dateText(result.bookedDate)}`];
    case 'WRONG_DATE':
      return result.leg === 'return'
        ? ['Друг датум', `Повратокот важи од ${dateText(result.validFrom)}`]
        : ['Друг датум', `Билетот е за ${dateText(result.bookedDate)}`];
    case 'EXPIRED':
      return ['Истечен', `Повратокот важеше до ${dateText(result.validUntil)}`];
    case 'VOID':
      return ['Поништен', 'Билетот е откажан или парите се вратени.'];
    default:
      return ['Не е наш билет', 'Кодот не е препознаен. Внесете го бројот под QR-кодот.'];
  }
}

function show(result) {
  const [word, reason] = words(result);
  const valid = result.result === 'VALID';
  fillVerdict(valid ? 'valid' : 'refused', word, reason);
  document.getElementById('verdict-name').textContent = result.name ?? '';
  document.getElementById('verdict-ticket').textContent = result.ticketNo
    ? [result.ticketNo, TYPES[result.type], FARES[result.fare], result.toName && `до ${result.toName}`]
      .filter(Boolean).join(', ')
    : '';
  document.getElementById('verdict-check').hidden = !(valid && result.checkId);
  navigator.vibrate?.(valid ? 80 : [200, 100, 200]);
  addRecent(word, valid ? 'ok' : 'no', result.name ? `${result.name} (${result.ticketNo})` : '');
  openVerdict(valid && !result.checkId);
}

function clearPassenger() {
  document.getElementById('verdict-name').textContent = '';
  document.getElementById('verdict-ticket').textContent = '';
  document.getElementById('verdict-check').hidden = true;
}

/** A verdict that isn't about a ticket: no connection, signed out */
function showNotice(word, reason, onNext) {
  fillVerdict('offline', word, reason);
  clearPassenger();
  verdict.dataset.next = onNext ? 'sign-in' : '';
  openVerdict(false);
}

function fillVerdict(kind, word, reason) {
  verdict.className = `verdict ${kind}`;
  verdict.dataset.next = '';
  document.getElementById('verdict-word').textContent = word;
  document.getElementById('verdict-reason').textContent = reason;
}

function openVerdict(clearsItself) {
  clearTimeout(dismissTimer);
  focusBefore = document.activeElement;
  verdict.hidden = false;
  // Only the verdict can be reached while it's up
  page.inert = true;
  document.querySelector('.bar').inert = true;
  const next = document.getElementById('verdict-next');
  next.textContent = verdict.dataset.next === 'sign-in' ? 'Најави се' : 'Следен патник';
  next.focus();
  if (clearsItself) dismissTimer = setTimeout(closeVerdict, VALID_SHOWN_MS);
}

function closeVerdict() {
  clearTimeout(dismissTimer);
  if (verdict.dataset.next === 'sign-in') {
    signInAgain();
    return;
  }
  verdict.hidden = true;
  page.inert = false;
  document.querySelector('.bar').inert = false;
  // Back where the driver was, without popping up the keyboard after a camera scan
  if (focusBefore === ticketNo) ticketNo.focus();
}

verdict.addEventListener('click', closeVerdict);
document.addEventListener('keydown', event => {
  if (!verdict.hidden && event.key === 'Escape') closeVerdict();
});

/** Adds a line to the recent checks and returns it */
function addRecent(word, kind, who) {
  const item = document.createElement('li');
  const time = document.createElement('time');
  const now = new Date();
  time.dateTime = now.toISOString();
  time.textContent = now.toLocaleTimeString('mk-MK', { hour: '2-digit', minute: '2-digit' });
  const what = document.createElement('span');
  what.className = `what ${kind}`;
  what.textContent = word;
  const whoText = document.createElement('span');
  whoText.className = 'who';
  whoText.textContent = who;
  item.append(time, what, document.createElement('span'), whoText);
  recent.prepend(item);
  while (recent.children.length > RECENT_SHOWN) recent.lastElementChild.remove();
  recentEmpty.hidden = true;
  return item;
}
