// The scanner page: reads QR codes with the camera (qr-scanner uses the phone's BarcodeDetector
// where it has one and its own decoder elsewhere, e.g. on iPhones), or takes a typed ticket number,
// and shows the server's verdict over the whole screen.
import QrScanner from './vendor/qr-scanner/1.4.2/qr-scanner.min.js';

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

const RUN_KEY = 'galeb.staff.run';
/** A valid ticket's verdict clears itself after this long; refusals wait for a tap */
const VALID_SHOWN_MS = 2500;
/** The camera keeps seeing the same code: ignore it for this long after a verdict */
const SAME_CODE_PAUSE_MS = 5000;
const RECENT_SHOWN = 8;

const TYPES = { adult: 'возрасен', student: 'студент', child: 'дете' };
const FARES = { one_way: 'во еден правец', return: 'повратен' };

let scanner = null;
let busy = false;
let lastCode = null;
let lastCodeAt = 0;
let dismissTimer = 0;
let focusBefore = null;

// The departure picked last time in this tab, if it's still on offer (pages reload during a shift)
const remembered = sessionStorage.getItem(RUN_KEY);
if (remembered && [...runSelect.options].some(option => option.value === remembered)) {
  runSelect.value = remembered;
}
runSelect.addEventListener('change', () => sessionStorage.setItem(RUN_KEY, runSelect.value));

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
  if (!document.hidden && SKOPJE_DAY.format(new Date()) !== page.dataset.today) window.location.reload();
});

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

async function check(code) {
  const [date, run] = runSelect.value.split('|');
  busy = true;
  manualSubmit.disabled = true;
  manualSubmit.textContent = 'Се проверува…';
  try {
    const response = await fetch(page.dataset.scanUrl, {
      method: 'POST',
      credentials: 'same-origin',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json',
        [page.dataset.csrfHeader]: page.dataset.csrfToken,
      },
      body: JSON.stringify({ token: code, run, date }),
    });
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
    show(body);
    if (body.result !== 'INVALID') ticketNo.value = '';
  } catch {
    showNotice('Нема врска', 'Билетот не е проверен. Проверете го интернетот и скенирајте повторно.');
  } finally {
    busy = false;
    manualSubmit.disabled = false;
    manualSubmit.textContent = 'Провери';
  }
}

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
  addRecent(result, word, valid);
  openVerdict(valid && !result.checkId);
}

/** A verdict that isn't about a ticket: no connection, signed out */
function showNotice(word, reason, onNext) {
  fillVerdict('offline', word, reason);
  document.getElementById('verdict-name').textContent = '';
  document.getElementById('verdict-ticket').textContent = '';
  document.getElementById('verdict-check').hidden = true;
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

function addRecent(result, word, valid) {
  const item = document.createElement('li');
  const time = document.createElement('time');
  const now = new Date();
  time.dateTime = now.toISOString();
  time.textContent = now.toLocaleTimeString('mk-MK', { hour: '2-digit', minute: '2-digit' });
  const what = document.createElement('span');
  what.className = `what ${valid ? 'ok' : 'no'}`;
  what.textContent = word;
  const who = document.createElement('span');
  who.className = 'who';
  who.textContent = result.name ? `${result.name} (${result.ticketNo})` : '';
  item.append(time, what, document.createElement('span'), who);
  recent.prepend(item);
  while (recent.children.length > RECENT_SHOWN) recent.lastElementChild.remove();
  recentEmpty.hidden = true;
}
