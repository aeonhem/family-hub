// Family Hub web app: the Android app's screens (android/.../ui/Screens.kt)
// for a browser, talking to web/server.py.
'use strict';

const FAMILY = ['Julian', 'Sally', 'Erlina'];
const DINNER_TIMES = ['17:30', '18:00', '18:30', '19:00'];
const DEFAULT_DINNER_TIME = '18:00';
const REFRESH_MS = 60 * 1000;
const WEATHER_MS = 60 * 60 * 1000; // new weather once it's an hour old
const TZ = 'Australia/Brisbane';

// Same names and colours as the Android app's Palette (Theme.kt); styles in app.css.
const THEMES = [
  { id: 'cinema', label: 'Cinema' },
  { id: 'teal', label: 'Teal' },
  { id: 'ocean', label: 'Ocean' },
  { id: 'berry', label: 'Berry' },
  { id: 'forest', label: 'Forest' },
  { id: 'night', label: 'Night' },
];

// Material outlined icons, the same ones the Android app uses.
const ICON = {
  today: 'M19 3h-1V1h-2v2H8V1H6v2H5c-1.11 0-1.99.9-1.99 2L3 19a2 2 0 0 0 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm0 16H5V9h14v10zm0-12H5V5h14v2zM7 11h5v5H7z',
  dinner: 'M16 6v8h3v8h2V2c-2.76 0-5 2.24-5 4zm-5 3H9V2H7v7H5V2H3v7c0 2.21 1.79 4 4 4v9h2v-9c2.21 0 4-1.79 4-4V2h-2v7z',
  chores: 'M22 5.18 10.59 16.6l-4.24-4.24 1.41-1.41 2.83 2.83 10-10L22 5.18zm-2.21 5.04c.13.57.21 1.17.21 1.78 0 4.42-3.58 8-8 8s-8-3.58-8-8 3.58-8 8-8c1.58 0 3.04.46 4.28 1.25l1.44-1.44A9.9 9.9 0 0 0 12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10c0-1.19-.22-2.33-.6-3.39l-1.61 1.61z',
  memos: 'M18 11v2h4v-2h-4zm-2 6.61c.96.71 2.21 1.65 3.2 2.39.4-.53.8-1.07 1.2-1.6-.99-.74-2.24-1.68-3.2-2.4-.4.54-.8 1.08-1.2 1.61zM20.4 5.6c-.4-.53-.8-1.07-1.2-1.6-.99.74-2.24 1.68-3.2 2.4.4.53.8 1.07 1.2 1.6.96-.72 2.21-1.65 3.2-2.4zM4 9c-1.1 0-2 .9-2 2v2c0 1.1.9 2 2 2h1v4h2v-4h1l5 3V6L8 9H4zm5.03 1.71L11 9.53v4.94l-1.97-1.18-.48-.29H4v-2h4.55l.48-.29zM15.5 12c0-1.33-.58-2.53-1.5-3.35v6.69c.92-.81 1.5-2.01 1.5-3.34z',
  lights: 'M9 21c0 .55.45 1 1 1h4c.55 0 1-.45 1-1v-1H9v1zm3-19C8.14 2 5 5.14 5 9c0 2.38 1.19 4.47 3 5.74V17c0 .55.45 1 1 1h6c.55 0 1-.45 1-1v-2.26c1.81-1.27 3-3.36 3-5.74 0-3.86-3.14-7-7-7zm2.85 11.1-.85.6V16h-4v-2.3l-.85-.6A4.997 4.997 0 0 1 7 9c0-2.76 2.24-5 5-5s5 2.24 5 5c0 1.63-.8 3.16-2.15 4.1z',
  shopping: 'M15.55 13c.75 0 1.41-.41 1.75-1.03l3.58-6.49A.996.996 0 0 0 20.01 4H5.21l-.94-2H1v2h2l3.6 7.59-1.35 2.44C4.52 15.37 5.48 17 7 17h12v-2H7l1.1-2h7.45zM6.16 6h12.15l-2.76 5H8.53L6.16 6zM7 18c-1.1 0-1.99.9-1.99 2S5.9 22 7 22s2-.9 2-2-.9-2-2-2zm10 0c-1.1 0-1.99.9-1.99 2s.89 2 1.99 2 2-.9 2-2-.9-2-2-2z',
  check: 'M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z',
  settings: 'M19.43 12.98c.04-.32.07-.64.07-.98 0-.34-.03-.66-.07-.98l2.11-1.65c.19-.15.24-.42.12-.64l-2-3.46a.5.5 0 0 0-.61-.22l-2.49 1c-.52-.4-1.08-.73-1.69-.98l-.38-2.65A.488.488 0 0 0 14 2h-4c-.25 0-.46.18-.49.42l-.38 2.65c-.61.25-1.17.59-1.69.98l-2.49-1a.566.566 0 0 0-.18-.03c-.17 0-.34.09-.43.25l-2 3.46c-.13.22-.07.49.12.64l2.11 1.65c-.04.32-.07.65-.07.98 0 .33.03.66.07.98l-2.11 1.65c-.19.15-.24.42-.12.64l2 3.46a.5.5 0 0 0 .61.22l2.49-1c.52.4 1.08.73 1.69.98l.38 2.65c.03.24.24.42.49.42h4c.25 0 .46-.18.49-.42l.38-2.65c.61-.25 1.17-.59 1.69-.98l2.49 1c.06.02.12.03.18.03.17 0 .34-.09.43-.25l2-3.46c.12-.22.07-.49-.12-.64l-2.11-1.65zm-1.98-1.71c.04.31.05.52.05.73 0 .21-.02.43-.05.73l-.14 1.13.89.7 1.08.84-.7 1.21-1.27-.51-1.04-.42-.9.68c-.43.32-.84.56-1.25.73l-1.06.43-.16 1.13-.2 1.35h-1.4l-.19-1.35-.16-1.13-1.06-.43c-.43-.18-.83-.41-1.23-.71l-.91-.7-1.06.43-1.27.51-.7-1.21 1.08-.84.89-.7-.14-1.13c-.03-.31-.05-.54-.05-.74s.02-.43.05-.73l.14-1.13-.89-.7-1.08-.84.7-1.21 1.27.51 1.04.42.9-.68c.43-.32.84-.56 1.25-.73l1.06-.43.16-1.13.2-1.35h1.39l.19 1.35.16 1.13 1.06.43c.43.18.83.41 1.23.71l.91.7 1.06-.43 1.27-.51.7 1.21-1.07.85-.89.7.14 1.13zM12 8c-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4-1.79-4-4-4zm0 6c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z',
};
const svg = (name) => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${ICON[name]}"/></svg>`;

const TABS = [
  { id: 'today', label: 'Today', heading: 'Today', icon: 'today' },
  { id: 'dinner', label: 'Dinner', heading: 'Dinner, next 7 days', icon: 'dinner' },
  { id: 'chores', label: 'Chores', heading: 'Chores', icon: 'chores' },
  { id: 'memos', label: 'Memos', heading: 'Memos', icon: 'memos' },
  { id: 'shopping', label: 'Shopping', heading: 'Shopping', icon: 'shopping' },
  { id: 'lights', label: 'Lights', heading: 'Lights', icon: 'lights' },
];

// One tap colours for the Lights tab: two whites, then colours. Same list as
// the Android app's Lights.kt.
const LIGHT_COLOURS = [
  { label: 'Warm white', temp: 0, swatch: '#ffd59e' },
  { label: 'Daylight', temp: 100, swatch: '#eef3ff' },
  { label: 'Red', color: '#ff0000' },
  { label: 'Orange', color: '#ff7a00' },
  { label: 'Yellow', color: '#ffd000' },
  { label: 'Green', color: '#00e050' },
  { label: 'Teal', color: '#00d0c0' },
  { label: 'Blue', color: '#0050ff' },
  { label: 'Purple', color: '#8a2be2' },
  { label: 'Pink', color: '#ff3fa4' },
];
const LIGHTS_SETTLE_MS = 1500; // Smart Life takes a moment to report a change back

// ---------- small helpers ----------

const store = {
  get(k) { try { return localStorage.getItem(k); } catch (_) { return null; } },
  set(k, v) { try { v == null ? localStorage.removeItem(k) : localStorage.setItem(k, v); } catch (_) { /* private mode */ } },
};

const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

// Dates are 'YYYY-MM-DD' strings in the family's time zone (the server says
// which day it is), so they compare as strings and never shift with the phone.
const DOW = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
const D = {
  parse(s) { const [y, m, d] = s.split('-').map(Number); return new Date(Date.UTC(y, m - 1, d)); },
  add(s, n) { return new Date(D.parse(s).getTime() + n * 864e5).toISOString().slice(0, 10); },
  dow(s) { return D.parse(s).getUTCDay(); },
  monday(s) { return D.add(s, -((D.dow(s) + 6) % 7)); },
  dayName(s) { return DOW[D.dow(s)]; },
  short(s) { return DOW[D.dow(s)].slice(0, 3); },
  num(s) { return D.parse(s).getUTCDate(); },
  long(s) { return `${D.dayName(s)} ${D.num(s)} ${MONTHS[D.parse(s).getUTCMonth()]}`; },
  medium(s) { return `${D.dayName(s)} ${D.num(s)} ${MONTHS[D.parse(s).getUTCMonth()].slice(0, 3)}`; },
};
// '18:30' -> '6:30pm', like the Android app.
function pretty(t) {
  const [h, m] = t.split(':').map(Number);
  return `${h % 12 || 12}:${String(m).padStart(2, '0')}${h < 12 ? 'am' : 'pm'}`;
}
const covers = (i, d) => i.day <= d && d <= i.end_day;
const isEveryone = (w) => !w || ['everyone', 'all'].includes(w.toLowerCase());

// ---------- state ----------

const S = {
  token: store.get('token'),
  me: store.get('me'),
  tab: 'today',
  today: null,
  items: [],
  focus: {}, // Erlina's school focus marks: {'2027-02-01': true, ...}
  focusStart: null, // first school day to mark (from the server)
  loaded: false,
  dialog: null,
  memoBody: '',
  memoTo: 'Everyone',
  loginError: '',
  push: 'unknown', // unsupported | install | ask | on | denied
  theme: store.get('theme') || 'cinema',
  weather: null,
  weatherFailed: false,
  lights: null, // null until loaded
  scenes: [],
  lightsError: '',
  goodnightMsg: '', // what the last Goodnight press did
  goodnightBusy: false,
  favs: null, // dinner favourites, null until loaded
  shopping: null, // {list, items, recent} from Bring!, null until loaded
  shoppingError: '',
  shopName: '',
  shopNote: '',
  shopUrgent: false, // add the next item to the Urgent section
};
if (!THEMES.some((t) => t.id === S.theme)) S.theme = 'cinema';

function applyTheme() {
  const root = document.documentElement;
  if (S.theme === 'teal') delete root.dataset.theme;
  else root.dataset.theme = S.theme;
  // The phone's status bar matches the page background.
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) meta.content = getComputedStyle(root).getPropertyValue('--ground').trim();
}
applyTheme();

// ---------- server ----------

async function api(path, body) {
  const resp = await fetch(path, {
    method: body === undefined ? 'GET' : 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${S.token}` },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (resp.status === 401) {
    S.token = null; store.set('token', null); render();
    throw new Error('Passcode needed');
  }
  const data = await resp.json().catch(() => ({}));
  if (!resp.ok) throw new Error(data.error || `Something went wrong (${resp.status})`);
  return data;
}

let refreshing = null;
let lastRefresh = 0;
async function refresh() {
  if (!S.token || !S.me) return;
  if (refreshing) return refreshing;
  lastRefresh = Date.now();
  refreshing = api('/api/items')
    .then((d) => {
      S.today = d.today; S.items = d.items; S.focus = d.focus || {}; S.focusStart = d.focus_start || null;
      S.loaded = true; render();
      if (S.favs === null) loadFavs();
    })
    .catch((e) => { if (S.token) snack(e.message); })
    .finally(() => { refreshing = null; });
  return refreshing;
}

// The server fetches it at most once an hour for everyone; this asks again
// once the copy here is an hour old.
let weatherLoading = false;
async function loadWeather() {
  if (!S.token || !S.me || weatherLoading) return;
  if (S.weather && Date.now() - S.weather.fetched_at < WEATHER_MS) return;
  weatherLoading = true;
  try {
    S.weather = await api('/api/weather'); S.weatherFailed = false;
  } catch (_) {
    S.weatherFailed = true;
  } finally {
    weatherLoading = false;
  }
  render();
}

let lightsLoading = false;
async function loadLights() {
  if (!S.token || !S.me || S.tab !== 'lights' || lightsLoading) return;
  lightsLoading = true;
  try {
    const d = await api('/api/lights');
    S.lights = d.lights; S.scenes = d.scenes; S.lightsError = '';
  } catch (e) {
    S.lightsError = e.message;
  } finally {
    lightsLoading = false;
  }
  render();
}

// Shows the change straight away, sends it, then reads back what the light really did.
let lightsSettle = null;
async function setLight(id, body, local) {
  const light = (S.lights || []).find((l) => l.id === id);
  if (!light) return;
  Object.assign(light, local);
  render();
  try {
    await api(`/api/lights/${encodeURIComponent(id)}`, body);
  } catch (e) {
    snack(e.message);
  }
  clearTimeout(lightsSettle);
  lightsSettle = setTimeout(loadLights, LIGHTS_SETTLE_MS);
}

async function loadFavs() {
  try {
    S.favs = (await api('/api/dinner/favourites')).favourites;
    render();
  } catch (_) { /* the chip row just stays hidden */ }
}

async function saveFav(meal) {
  try {
    S.favs = (await api('/api/dinner/favourites', { add: meal })).favourites;
    snack(`Saved ${meal} as a favourite`);
  } catch (e) {
    snack(e.message);
  }
  render();
}

async function goodnight(fade) {
  if (S.goodnightBusy) return;
  S.goodnightBusy = true; S.goodnightMsg = fade ? 'Starting the 30 second fade…' : 'Turning the lights off…'; render();
  try {
    const r = await api('/api/lights/goodnight', { fade });
    const done = [...r.turned_off, ...r.fading];
    const parts = [];
    if (r.turned_off.length) parts.push(`turned off ${r.turned_off.join(', ')}`);
    if (r.fading.length) parts.push(`fading ${r.fading.join(', ')} (off in 30 seconds)`);
    let msg = parts.length ? `Goodnight: ${parts.join('; ')}.` : 'Goodnight: no lights to turn off.';
    if (r.failed.length) {
      msg = `${done.length ? msg + ' ' : ''}Could not turn off: ${r.failed.map((f) => `${f.name} (${f.reason})`).join(', ')}.`;
    }
    S.goodnightMsg = msg;
  } catch (e) {
    S.goodnightMsg = `Could not turn off: ${e.message}`;
  }
  S.goodnightBusy = false;
  render();
  clearTimeout(lightsSettle);
  lightsSettle = setTimeout(loadLights, fade ? 35000 : LIGHTS_SETTLE_MS);
}

let shoppingLoading = false;
async function loadShopping() {
  if (!S.token || !S.me || S.tab !== 'shopping' || shoppingLoading) return;
  shoppingLoading = true;
  try {
    S.shopping = await api('/api/shopping'); S.shoppingError = '';
  } catch (e) {
    S.shoppingError = e.message;
  } finally {
    shoppingLoading = false;
  }
  render();
}

// Changes show straight away; the list is then read back from Bring!.
async function shop(path, body, okText) {
  try {
    await api(path, body);
    if (okText) snack(okText);
  } catch (e) {
    snack(e.message);
  }
  await loadShopping();
}

async function write(path, body, okText) {
  try {
    await api(path, body);
    if (okText) snack(okText);
  } catch (e) {
    snack(e.message);
  }
  await refresh();
}

// ---------- screens ----------

function render() {
  const app = document.getElementById('app');
  // Keep the cursor where it was when a refresh redraws the page.
  const active = document.activeElement;
  const focusId = active && active.id;
  const sel = focusId && 'selectionStart' in active ? [active.selectionStart, active.selectionEnd] : null;

  if (!S.token) app.innerHTML = loginScreen();
  else if (!S.me) app.innerHTML = whoScreen();
  else app.innerHTML = mainScreen() + (S.dialog ? dialogHtml() : '');

  if (focusId) {
    const el = document.getElementById(focusId);
    if (el) {
      el.focus({ preventScroll: true });
      if (sel) try { el.setSelectionRange(sel[0], sel[1]); } catch (_) { /* not a text field */ }
    }
  }
  // Set here rather than in a style attribute, which the page's security policy blocks.
  app.querySelectorAll('[data-pct]').forEach((el) => { el.style.width = `${el.dataset.pct}%`; });
  app.querySelectorAll('[data-swatch]').forEach((el) => { el.style.background = el.dataset.swatch; });
}

function loginScreen() {
  return `<div class="setup">
    <h1>Family Hub</h1>
    <p>Enter the family passcode to open dinner, chores and memos.</p>
    <form class="rows" data-form="login">
      <div class="field"><input id="passcode" type="password" autocomplete="current-password" placeholder=" " required><label for="passcode">Passcode</label></div>
      ${S.loginError ? `<div class="error-text">${esc(S.loginError)}</div>` : ''}
      <button class="btn block" type="submit">Open</button>
    </form>
  </div>`;
}

function whoScreen() {
  return `<div class="setup">
    <h1>Who's using this phone?</h1>
    <p>Memos and ticked chores will be signed with your name.</p>
    <div class="rows">${FAMILY.map((n) => `<button class="pick" data-action="me" data-name="${n}">${n}</button>`).join('')}</div>
  </div>`;
}

function mainScreen() {
  const tab = TABS.find((t) => t.id === S.tab);
  let body = '<p class="empty">Loading…</p>';
  if (S.tab === 'lights') body = lightsTab();
  else if (S.tab === 'shopping') body = shoppingTab();
  else if (S.loaded) body = { today: todayTab, dinner: dinnerTab, chores: choresTab, memos: memosTab }[S.tab]();
  const inert = S.dialog?.type === 'confirm-memo' ? ' inert' : '';
  return `<main class="main"${inert}>
    <header class="header">
      <div class="titles">
        <div class="date">${S.today ? D.long(S.today) : '&nbsp;'}</div>
        <h1>${tab.heading}</h1>
      </div>
      <button class="cog" data-action="settings" aria-label="Settings">${svg('settings')}</button>
    </header>
    ${body}
  </main>
  <nav class="nav"${inert}>${navTabs().map((t) => `
    <button data-action="tab" data-tab="${t.id}" ${t.id === S.tab ? 'aria-current="page"' : ''}>
      <span class="pill-ind">${svg(t.icon)}</span>${t.label}
    </button>`).join('')}
  </nav>`;
}

// ---------- Today ----------

function todayTab() {
  const today = S.today;
  const dinner = S.items.find((i) => i.kind === 'dinner' && covers(i, today));
  const chores = choresFor((i) => covers(i, today));
  const now = Date.now();
  // Anything not over yet, so a Mon-Fri camp shows every day it runs.
  const comingUp = S.items.filter((i) => i.kind === 'event' && i.day <= D.add(today, 7) &&
    (i.time ? i.ends_at > now : i.end_day >= today)).slice(0, 5);
  const memo = latest(S.items.filter((i) => i.kind === 'memo' && i.day >= D.add(today, -7)));
  const done = chores.filter((c) => c.done).length;

  return `<div class="stack">
    ${weatherCard()}
    ${focusCard()}
    <button class="dinner-hero" data-action="dinner" data-day="${today}">
      <span class="label">${svg('dinner')}Dinner tonight${dinner && dinner.time ? ` · ${pretty(dinner.time)}` : ''}</span>
      <span class="meal">${dinner ? esc(dinner.title) : 'Not planned yet'}</span>
      <span class="sub">${dinner && dinner.cook ? `${esc(dinner.cook)} is cooking` : dinner ? 'Tap to edit' : 'Tap to plan it'}</span>
    </button>

    <section class="card">
      <div class="card-head"><span class="card-title">Chores today</span><span class="small-muted">${done} of ${chores.length} done</span></div>
      <div class="progress"><div data-pct="${chores.length ? (100 * done) / chores.length : 0}"></div></div>
      ${chores.length ? chores.map((c) => choreRow(c)).join('') : '<div class="empty">Nothing to do today.</div>'}
    </section>

    ${pushBanner()}

    ${comingUp.length ? `<section class="card">
      <div class="card-title">Coming up</div>
      ${comingUp.map((e) => {
        const when = e.day === today && e.time ? pretty(e.time) : covers(e, today) ? 'Today' : D.short(e.day);
        return `<div class="upcoming"><span class="when">${when}</span><span>${esc(e.title)}</span></div>`;
      }).join('')}
    </section>` : ''}

    ${memo ? `<div class="memo-banner">${svg('memos')}<div class="body">
      <span class="meta">Latest memo · ${esc(memoMeta(memo))}</span><span class="text">${esc(memo.title)}</span>
    </div></div>` : ''}
  </div>`;
}

// Erlina's IEP goal: one tap each school day, Focused or Not focused.
// Her phone can mark it; Julian and Sally see what she chose.
const KID = 'Erlina';
const isSchoolDay = (d) => D.dow(d) >= 1 && D.dow(d) <= 5;

function focusCard() {
  const today = S.today;
  if (!S.focusStart || today < S.focusStart || !isSchoolDay(today)) return '';
  const mark = S.focus[today];
  const mine = S.me === KID;
  const week = [0, 1, 2, 3, 4].map((n) => D.add(D.monday(today), n));
  const focused = week.filter((d) => S.focus[d] === true).length;
  const notFocused = week.filter((d) => S.focus[d] === false).length;
  const choice = mine
    ? `<div class="pills">
        ${pill('Focused', mark === true, 'focus', 'yes')}
        ${pill('Not focused', mark === false, 'focus', 'no')}
      </div>`
    : `<div class="small-muted">${mark === undefined ? `${KID} hasn't marked today yet.` : `${KID} marked today ${mark ? 'Focused' : 'Not focused'}.`}</div>`;
  return `<section class="card">
    <div class="card-head"><span class="card-title">School focus today</span><span class="small-muted">${focused} focused · ${notFocused} not this week</span></div>
    ${choice}
    <div class="week">${week.map((d) => {
      const m = S.focus[d];
      return `<div class="${m === true ? 'all' : m === false ? 'some' : ''}">${D.short(d)[0]}</div>`;
    }).join('')}</div>
  </section>`;
}

const clockFmt = new Intl.DateTimeFormat('en-GB', { timeZone: TZ, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });

function weatherCard() {
  const w = S.weather;
  if (!w) {
    return `<section class="card">
      <div class="card-title">Weather</div>
      <div class="empty">${S.weatherFailed ? "Can't get the weather right now. It'll try again soon." : 'Checking the weather…'}</div>
    </section>`;
  }
  const deg = (n) => `${Math.round(n)}°`;
  return `<section class="card weather">
    <span class="icon" aria-hidden="true">${esc(w.icon)}</span>
    <div class="now">
      <span class="temp">${deg(w.temp)}&nbsp; ${esc(w.label)}</span>
      <span class="small-muted">${esc(w.place)} · feels like ${deg(w.feels)}</span>
    </div>
    <div class="range">
      <span>${deg(w.high)} / ${deg(w.low)}</span>
      ${w.rain == null ? '' : `<span class="rain">Rain ${Math.round(w.rain)}%</span>`}
    </div>
    <div class="updated">Updated ${pretty(clockFmt.format(new Date(w.fetched_at)))}</div>
  </section>`;
}

// ---------- Dinner ----------

function dinnerTab() {
  const today = S.today;
  const week = [0, 1, 2, 3, 4, 5, 6].map((n) => D.add(today, n));
  const tomorrow = D.add(today, 1);
  const favs = S.favs && S.favs.length ? `<section class="favourites" aria-label="Favourites">
      <div class="field-label">Favourites · tap to set ${esc(D.short(tomorrow))}'s dinner</div>
      <div class="pills">${S.favs.map((f) => `<button class="pill" data-action="fav-dinner" data-value="${esc(f)}">${esc(f)}</button>`).join('')}</div>
    </section>` : '';
  return `<div class="stack tight">${favs}${week.map((day) => {
    const d = dinnerOn(day);
    const detail = [d && d.cook, d && d.time && pretty(d.time), day === today ? 'tonight' : null].filter(Boolean);
    return `<button class="day-row ${day === today ? 'today' : ''}" data-action="dinner" data-day="${day}">
      <span class="dcol"><span class="dow">${D.short(day).toUpperCase()}</span><span class="dnum">${D.num(day)}</span></span>
      <span>
        <span class="meal ${d ? '' : 'none'}">${d ? esc(d.title) : 'Not planned yet'}</span>
        <span class="detail">${d ? esc(detail.join(' · ')) : 'Tap to add'}</span>
      </span>
    </button>`;
  }).join('')}</div>`;
}

function dinnerOn(day) {
  return S.items.find((i) => i.kind === 'dinner' && i.day === day);
}

// ---------- Chores ----------

function choresTab() {
  const today = S.today;
  const weekStart = D.monday(today);
  const weekEnd = D.add(weekStart, 6);
  const week = [0, 1, 2, 3, 4, 5, 6].map((n) => D.add(weekStart, n));
  // Unticked chores from earlier days are cleared at midnight, so they're left out here too.
  const visible = (i) => i.done || i.end_day >= today;
  const erlina = S.items.filter((i) => i.kind === 'chore' && visible(i) && (i.for || '').toLowerCase() === 'erlina');
  // Chores Erlina ticked herself this week, whoever they were for.
  const ticked = S.items.filter((i) => i.kind === 'chore' && i.done && (i.done_by || '').toLowerCase() === 'erlina' &&
    i.day <= weekEnd && i.end_day >= weekStart).length;
  const chores = choresFor((i) => visible(i) && i.day <= weekEnd && i.end_day >= weekStart);

  return `<div class="stack">
    <section class="card">
      <div class="card-head"><span class="card-title">Erlina's week</span><span class="small-muted">${ticked} ticked this week</span></div>
      <div class="week">${week.map((d) => {
        const dayChores = erlina.filter((c) => c.day === d);
        const cls = !dayChores.length || d > today ? '' : dayChores.every((c) => c.done) ? 'all' : 'some';
        return `<div class="${cls}">${D.short(d)[0]}</div>`;
      }).join('')}</div>
    </section>

    <section class="card">
      <div class="card-title">All chores</div>
      ${chores.length ? chores.map((c) => choreRow(c, true)).join('') : '<div class="empty">No chores this week yet.</div>'}
    </section>

    <button class="btn-outline" data-action="add-chore">Add a chore</button>
  </div>`;
}

/** Chores matching keep, open ones first, then by day. */
function choresFor(keep) {
  return S.items.filter((i) => i.kind === 'chore' && keep(i))
    .sort((a, b) => (a.done - b.done) || a.day.localeCompare(b.day) || a.title.localeCompare(b.title));
}

function choreRow(c, showDay = false) {
  const today = S.today;
  const dayText = covers(c, today) ? 'Today' : D.short(c.day);
  const sub = [c.for || 'Anyone', showDay ? dayText : null, c.repeats ? 'repeats' : null,
    c.done_by ? `ticked by ${c.done_by}` : null].filter(Boolean);
  return `<button class="chore ${c.done ? 'done' : ''}" role="checkbox" aria-checked="${c.done}" data-action="chore" data-id="${esc(c.id)}"
      aria-label="${c.done ? 'Untick' : 'Tick'} ${esc(c.title)}">
    <span class="box">${c.done ? svg('check') : ''}</span>
    <span><span class="name">${esc(c.title)}</span><span class="sub">${esc(sub.join(' · '))}</span></span>
  </button>`;
}

// ---------- Memos ----------

function memosTab() {
  const memos = S.items.filter((i) => i.kind === 'memo').sort((a, b) => (b.start_at || 0) - (a.start_at || 0));
  const targets = ['Everyone', ...FAMILY.filter((n) => n !== S.me)];
  if (!targets.includes(S.memoTo)) S.memoTo = 'Everyone';
  return `<div class="stack tight">
    <section class="card">
      <div class="field"><textarea id="memo-body" placeholder=" " rows="3" maxlength="1000">${esc(S.memoBody)}</textarea><label for="memo-body">New memo</label></div>
      <div class="pills">${targets.map((n) => pill(n, S.memoTo === n, 'memo-to')).join('')}</div>
      <button class="btn block" data-action="send-memo" ${S.memoBody.trim() ? '' : 'disabled'}>Send to ${S.memoTo === 'Everyone' ? 'everyone' : S.memoTo}</button>
    </section>
    ${pushBanner()}
    ${memos.length ? memos.map((m) => `<div class="memo-card"><span class="meta">${esc(memoMeta(m, true))}</span><span class="text">${esc(m.title)}</span></div>`).join('')
      : '<p class="empty padded">No memos yet.</p>'}
    <div class="footnote">Using Family Hub as ${esc(S.me)} · <button class="link" data-action="switch-me">Change</button></div>
  </div>`;
}

function latest(memos) {
  return memos.reduce((best, m) => (!best || (m.start_at || 0) > (best.start_at || 0) ? m : best), null);
}

function memoMeta(m, withTo = false) {
  const today = S.today;
  const when = m.day === today && m.time ? pretty(m.time) : m.day === D.add(today, -1) ? 'Yesterday' : D.dayName(m.day);
  const who = m.from || 'Someone';
  const to = isEveryone(m.for) ? 'everyone' : m.for;
  return withTo ? `${who} to ${to} · ${when}` : `${who}, ${when}`;
}

// ---------- Shopping (Bring!) ----------

function shoppingTab() {
  const sh = S.shopping;
  if (sh === null) {
    return `<p class="empty padded">${S.shoppingError ? esc(S.shoppingError) : 'Opening the shopping list…'}</p>`;
  }
  const onList = new Set(sh.items.map((i) => i.name.toLowerCase()));
  const recent = sh.recent.filter((i) => !onList.has(i.name.toLowerCase()));
  const urgent = sh.items.filter((i) => i.urgent), everyday = sh.items.filter((i) => !i.urgent);
  const rows = (items) => items.map((i) => `<div class="shop-row">
        <button class="chore" role="checkbox" aria-checked="false" data-action="shop-done" data-id="${esc(i.id)}" aria-label="Got ${esc(i.name)}">
          <span class="box"></span>
          <span><span class="name">${esc(i.name)}</span>${i.note ? `<span class="sub">${esc(i.note)}</span>` : ''}</span>
        </button>
        <button class="link move" data-action="shop-urgent" data-id="${esc(i.id)}" ${i.id ? '' : 'disabled'}
          aria-label="Move ${esc(i.name)} to ${i.urgent ? 'Everyday' : 'Urgent'}">${i.urgent ? 'Make everyday' : 'Make urgent'}</button>
      </div>`).join('');
  return `<div class="stack tight">
    ${S.shoppingError ? `<div class="error-text">${esc(S.shoppingError)}</div>` : ''}
    <section class="card">
      <div class="field"><input id="shop-name" maxlength="60" placeholder=" " autocomplete="off" value="${esc(S.shopName)}"><label for="shop-name">Add an item</label></div>
      <div class="field"><input id="shop-note" maxlength="80" placeholder=" " autocomplete="off" value="${esc(S.shopNote)}"><label for="shop-note">Note, e.g. 2 litres (optional)</label></div>
      <div class="pills">
        <button class="pill" data-action="shop-urgent-set" data-urgent="false" aria-pressed="${!S.shopUrgent}">Everyday</button>
        <button class="pill urgent" data-action="shop-urgent-set" data-urgent="true" aria-pressed="${S.shopUrgent}">Urgent</button>
      </div>
      <button class="btn block" data-action="shop-add" ${S.shopName.trim() ? '' : 'disabled'}>Add to ${S.shopUrgent ? 'Urgent' : 'Everyday'}</button>
    </section>
    <section class="card urgent-list">
      <div class="card-head"><span class="card-title urgent-title">Urgent</span><span class="small-muted">${urgent.length} to buy</span></div>
      ${urgent.length ? rows(urgent) : '<div class="empty">Nothing urgent.</div>'}
    </section>
    <section class="card">
      <div class="card-head"><span class="card-title">Everyday</span><span class="small-muted">${everyday.length} to buy</span></div>
      ${everyday.length ? rows(everyday) : '<div class="empty">Nothing to buy. Nice.</div>'}
    </section>
    ${recent.length ? `<section class="card">
      <div class="card-title">Bought recently</div>
      <div class="pills">${recent.map((i) => `<button class="pill" data-action="shop-again" data-name="${esc(i.name)}" data-note="${esc(i.note)}">${esc(i.name)}</button>`).join('')}</div>
    </section>` : ''}
  </div>`;
}

// ---------- Lights ----------

function lightsTab() {
  if (S.lights === null) {
    return `<p class="empty padded">${S.lightsError ? esc(S.lightsError) : 'Finding the lights…'}</p>`;
  }
  const failedMsg = S.goodnightMsg.includes('Could not');
  return `<div class="stack tight">
    <div class="goodnight">
      <div class="goodnight-buttons">
        <button class="btn round" data-action="goodnight" data-fade="false" ${S.goodnightBusy ? 'disabled' : ''}>Goodnight</button>
        <button class="btn round" data-action="goodnight" data-fade="true" ${S.goodnightBusy ? 'disabled' : ''}>Goodnight (30s fade)</button>
      </div>
      ${S.goodnightMsg ? `<p class="${failedMsg ? 'error-text' : 'empty'}" role="status">${esc(S.goodnightMsg)}</p>` : ''}
    </div>
    ${S.lightsError ? `<div class="error-text">${esc(S.lightsError)}</div>` : ''}
    ${S.lights.length ? S.lights.map(lightCard).join('')
      : '<p class="empty padded">No lights yet. Add them in the Smart Life app, then come back here.</p>'}
  </div>`;
}

const rgb = (hex) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
const nearColour = (a, b) => !!a && !!b && rgb(a).every((v, i) => Math.abs(v - rgb(b)[i]) < 24);

function lightStatus(l) {
  if (!l.online) return "Offline. Check it's powered and on Wi-Fi.";
  if (!l.on) return 'Off';
  const scene = l.mode === 'scene' && S.scenes.find((s) => s.id === l.scene);
  return [scene ? scene.label : null, l.brightness != null && l.mode !== 'scene' ? `${l.brightness}%` : null]
    .filter(Boolean).join(' · ') || 'On';
}

function lightCard(l) {
  const lit = l.on && l.online;
  const id = esc(l.id);
  const swatches = LIGHT_COLOURS.filter((c) => (c.temp != null ? l.can.temp : l.can.color)).map((c) => {
    const picked = c.temp != null ? l.mode === 'white' && l.temp != null && Math.abs(l.temp - c.temp) <= 10
      : l.mode === 'colour' && nearColour(l.color, c.color);
    return `<button class="swatch-btn" data-action="light-colour" data-id="${id}" data-label="${esc(c.label)}"
      aria-pressed="${picked}" aria-label="${esc(c.label)}" data-swatch="${c.swatch || c.color}"></button>`;
  }).join('');
  return `<section class="card light ${lit ? 'lit' : ''}">
    <div class="light-head">
      <span class="bulb" ${lit && l.mode === 'colour' && l.color ? `data-swatch="${l.color}"` : ''}>${svg('lights')}</span>
      <span class="light-name"><span class="card-title">${esc(l.name)}</span><span class="small-muted">${esc(lightStatus(l))}</span></span>
      <button class="toggle" role="switch" aria-checked="${l.on}" aria-label="${esc(l.name)} on or off"
        data-action="light-toggle" data-id="${id}" ${l.online ? '' : 'disabled'}><i></i></button>
    </div>
    ${lit && l.brightness != null && l.mode !== 'scene' ? `<input class="dim" type="range" min="1" max="100" value="${l.brightness}"
      data-light="${id}" aria-label="${esc(l.name)} brightness">` : ''}
    ${lit && swatches ? `<div class="swatches">${swatches}
      ${l.can.color ? `<label class="swatch-btn custom" aria-label="Pick any colour"><input type="color" data-light="${id}"
        value="${l.mode === 'colour' && l.color ? l.color : '#ff7a00'}"></label>` : ''}</div>` : ''}
    ${lit && l.can.scenes && S.scenes.length ? `<div class="pills">${S.scenes.map((s) =>
      `<button class="pill" aria-pressed="${l.mode === 'scene' && l.scene === s.id}" data-action="light-scene"
        data-id="${id}" data-value="${esc(s.id)}">${esc(s.label)}</button>`).join('')}</div>` : ''}
  </section>`;
}

// ---------- dialogs ----------

function pill(label, selected, action, value = label) {
  return `<button class="pill" aria-pressed="${selected}" data-action="${action}" data-value="${esc(value)}">${esc(label)}</button>`;
}

function dialogHtml() {
  const d = S.dialog;
  if (d.type === 'confirm-memo') {
    return `<div class="scrim" data-action="close-dialog"><div class="dialog memo-confirm" role="dialog" aria-modal="true" aria-labelledby="dlg-title" aria-describedby="memo-warning">
      <h2 id="dlg-title">Send to everyone?</h2>
      <div id="memo-warning">This will send a notification to everyone in the family.</div>
      <div class="actions">
        <button class="btn-text" data-action="close-dialog">Cancel</button>
        <button class="btn" data-action="confirm-memo">Send to everyone</button>
      </div>
    </div></div>`;
  }
  if (d.type === 'settings') {
    return `<div class="scrim" data-action="close-dialog"><div class="dialog" role="dialog" aria-modal="true" aria-labelledby="dlg-title">
      <h2 id="dlg-title">Settings</h2>
      <div class="body">
        <div class="field-label">Person</div>
        <div class="who-row"><span>Using Family Hub as ${esc(S.me)}</span><button class="btn-text" data-action="switch-me">Change person</button></div>
        <div class="field-label">Theme</div>
        <div role="radiogroup" aria-label="Theme">${THEMES.map((t) => `
          <button class="theme-row" role="radio" aria-checked="${S.theme === t.id}" data-action="theme" data-value="${t.id}">
            <span class="swatch ${t.id}" aria-hidden="true"><i></i><i></i></span>
            <span class="name">${t.label}</span>${S.theme === t.id ? svg('check') : ''}
          </button>`).join('')}
        </div>
      </div>
      <div class="actions"><button class="btn-text" data-action="close-dialog">Done</button></div>
    </div></div>`;
  }
  if (d.type === 'dinner') {
    const times = [...new Set([...DINNER_TIMES, d.time])].sort();
    return `<div class="scrim" data-action="close-dialog"><div class="dialog" role="dialog" aria-modal="true" aria-labelledby="dlg-title">
      <h2 id="dlg-title">Dinner on ${D.medium(d.day)}</h2>
      <div class="body">
        <div class="field"><input id="meal" placeholder=" " value="${esc(d.meal)}" maxlength="200" autocomplete="off"><label for="meal">What's for dinner</label></div>
        <div class="field-label">Time</div>
        <div class="pills">${times.map((t) => pill(pretty(t), d.time === t, 'dinner-time', t)).join('')}</div>
        <div class="field-label">Who's cooking</div>
        <div class="pills">${[...FAMILY, 'Takeaway'].map((n) => pill(n, d.cook === n, 'dinner-cook')).join('')}</div>
      </div>
      <div class="actions">
        <button class="btn-text" data-action="save-fav" ${d.meal.trim() ? '' : 'disabled'}>+ Save as favourite</button>
        <button class="btn-text" data-action="close-dialog">Cancel</button>
        <button class="btn round" data-action="save-dinner" ${d.meal.trim() ? '' : 'disabled'}>Save</button>
      </div>
    </div></div>`;
  }
  const today = S.today;
  const days = [0, 1, 2, 3, 4, 5, 6].map((n) => D.add(today, n));
  const label = (day) => (day === today ? 'Today' : day === D.add(today, 1) ? 'Tomorrow' : `${D.short(day)} ${D.num(day)}`);
  return `<div class="scrim" data-action="close-dialog"><div class="dialog" role="dialog" aria-modal="true" aria-labelledby="dlg-title">
    <h2 id="dlg-title">Add a chore</h2>
    <div class="body">
      <div class="field"><input id="chore-title" placeholder=" " value="${esc(d.title)}" maxlength="200" autocomplete="off"><label for="chore-title">Chore</label></div>
      <div class="field-label">Who</div>
      <div class="pills">${[...FAMILY, 'Anyone'].map((n) => pill(n, d.who === n, 'chore-who')).join('')}</div>
      <div class="field-label">When</div>
      <div class="pills">${days.map((day) => pill(label(day), d.day === day, 'chore-day', day)).join('')}</div>
    </div>
    <div class="actions">
      <button class="btn-text" data-action="close-dialog">Cancel</button>
      <button class="btn round" data-action="save-chore" ${d.title.trim() ? '' : 'disabled'}>Add</button>
    </div>
  </div></div>`;
}

// ---------- tab order: each person's 3 most recent tabs first ----------
// Worked out once per page load, so the buttons do not jump while you tap.

const RECENT_KEEP = 3;
const recentKey = () => 'recentTabs:' + (S.me || '');
const recentTabs = () => (store.get(recentKey()) || '').split(',').filter(Boolean);

function tabOrder(all, recent) {
  const front = [...new Set(recent)].filter((id) => all.some((t) => t.id === id)).slice(0, RECENT_KEEP)
    .map((id) => all.find((t) => t.id === id));
  return front.concat(all.filter((t) => !front.includes(t)));
}

let navOrder = null;
let navFor = null;
function navTabs() {
  if (!navOrder || navFor !== S.me) { navOrder = tabOrder(TABS, recentTabs()); navFor = S.me; }
  return navOrder;
}

function startTab() {
  const q = new URLSearchParams(location.search).get('tab');
  if (q && TABS.some((t) => t.id === q)) return q;
  if (!S.me) return TABS[0].id;
  return (navTabs()[0] || TABS[0]).id;
}

function noteTab(id) {
  store.set(recentKey(), [id, ...recentTabs().filter((x) => x !== id)].slice(0, RECENT_KEEP).join(','));
}

// ---------- actions ----------

function sendMemo() {
  const body = S.memoBody.trim();
  if (!body) return;
  const to = S.memoTo;
  S.memoBody = ''; render();
  write('/api/memos', { body, to, from: S.me }, `Sent to ${isEveryone(to) ? 'everyone' : to}`);
}

function selectTab(id) {
  S.tab = id;
  noteTab(id);
  history.replaceState(null, '', '/');
  render(); window.scrollTo(0, 0);
  loadLights(); loadShopping();
  if (!S.dialog && Date.now() - lastRefresh > 5000) refresh();
}

const actions = {
  focus(el) {
    const day = S.today;
    const want = el.dataset.value === 'yes';
    // Tapping the chosen one again clears the day.
    const focused = S.focus[day] === want ? null : want;
    if (focused === null) delete S.focus[day]; else S.focus[day] = focused;
    render();
    write('/api/focus', { day, focused }, focused === null ? 'Cleared' : focused ? 'Marked Focused' : 'Marked Not focused');
  },

  tab(el) { selectTab(el.dataset.tab); },

  'shop-add'() {
    const name = S.shopName.trim(), note = S.shopNote.trim(), urgent = S.shopUrgent;
    if (!name) return;
    S.shopName = ''; S.shopNote = ''; S.shopUrgent = false;
    if (S.shopping) S.shopping.items.push({ id: '', name, note, urgent });
    render(); focusSoon('shop-name');
    shop('/api/shopping', { name, note, urgent }, `Added ${name}${urgent ? ' to Urgent' : ''}`);
  },
  'shop-urgent-set'(el) {
    S.shopUrgent = el.dataset.urgent === 'true';
    render();
  },
  'shop-urgent'(el) {
    const item = el.dataset.id && S.shopping.items.find((i) => i.id === el.dataset.id);
    if (!item) return;
    item.urgent = !item.urgent;
    render();
    shop(`/api/shopping/${encodeURIComponent(item.id)}/urgent`, { urgent: item.urgent },
      `${item.name} moved to ${item.urgent ? 'Urgent' : 'Everyday'}`);
  },
  'shop-again'(el) {
    const { name, note } = el.dataset;
    S.shopping.items.push({ id: '', name, note, urgent: false });
    render();
    shop('/api/shopping', { name, note }, `Added ${name}`);
  },
  'shop-done'(el) {
    // A just-added item has no id until the list is read back from Bring!.
    const item = el.dataset.id && S.shopping.items.find((i) => i.id === el.dataset.id);
    if (!item) return;
    S.shopping.items = S.shopping.items.filter((i) => i !== item);
    render();
    shop(`/api/shopping/${encodeURIComponent(item.id)}/done`, {}, `Got ${item.name}`);
  },

  'light-toggle'(el) {
    const l = S.lights.find((x) => x.id === el.dataset.id);
    setLight(l.id, { on: !l.on }, { on: !l.on });
  },
  'light-colour'(el) {
    const c = LIGHT_COLOURS.find((x) => x.label === el.dataset.label);
    if (c.temp != null) setLight(el.dataset.id, { temp: c.temp }, { mode: 'white', temp: c.temp });
    else setLight(el.dataset.id, { color: c.color }, { mode: 'colour', color: c.color });
  },
  'light-scene'(el) {
    setLight(el.dataset.id, { scene: el.dataset.value }, { mode: 'scene', scene: el.dataset.value });
  },
  me(el) {
    S.me = el.dataset.name; store.set('me', S.me);
    S.tab = startTab();
    render(); refresh(); loadWeather(); loadLights(); loadShopping(); syncPush();
  },
  'switch-me'() {
    S.me = null; store.set('me', null);
    navOrder = null; navFor = null;
    history.replaceState(null, '', '/');
    render();
  },

  chore(el) {
    const c = S.items.find((i) => i.id === el.dataset.id);
    if (!c) return;
    // Flip it on screen straight away; the calendar write follows.
    c.done = !c.done;
    c.done_by = c.done ? S.me : null;
    render();
    let okText = null;
    if (c.done) {
      const todays = choresFor((i) => covers(i, S.today) && (i.for || '').toLowerCase() === S.me.toLowerCase());
      if (todays.some((i) => i.id === c.id)) okText = `Nice! ${todays.filter((i) => i.done).length} of ${todays.length} done today`;
    }
    write(`/api/chores/${encodeURIComponent(c.id)}/done`, { done: c.done, by: S.me }, okText);
  },

  dinner(el) {
    const existing = dinnerOn(el.dataset.day) ||
      (el.dataset.day === S.today ? S.items.find((i) => i.kind === 'dinner' && covers(i, S.today)) : null);
    S.dialog = {
      type: 'dinner', day: el.dataset.day, id: existing ? existing.id : null,
      meal: existing ? existing.title : '', cook: existing ? existing.cook : null,
      time: (existing && existing.time) || DEFAULT_DINNER_TIME,
    };
    render(); focusSoon('meal');
  },
  'fav-dinner'(el) {
    // One tap: tomorrow's dinner becomes this meal (keeping its time and cook if it had one).
    const day = D.add(S.today, 1);
    const meal = el.dataset.value;
    const existing = dinnerOn(day);
    write('/api/dinner', { id: existing ? existing.id : null, day, time: (existing && existing.time) || DEFAULT_DINNER_TIME,
      meal, cook: existing ? existing.cook : null }, `Dinner on ${D.medium(day)} is ${meal}`);
  },
  'save-fav'() { saveFav(S.dialog.meal.trim()); },
  goodnight(el) { goodnight(el.dataset.fade === 'true'); },
  'dinner-time'(el) { S.dialog.time = el.dataset.value; render(); },
  'dinner-cook'(el) { S.dialog.cook = S.dialog.cook === el.dataset.value ? null : el.dataset.value; render(); },
  'save-dinner'() {
    const d = S.dialog;
    S.dialog = null; render();
    write('/api/dinner', { id: d.id, day: d.day, time: d.time, meal: d.meal.trim(), cook: d.cook });
  },

  'add-chore'() { S.dialog = { type: 'chore', title: '', who: 'Erlina', day: S.today }; render(); focusSoon('chore-title'); },
  'chore-who'(el) { S.dialog.who = el.dataset.value; render(); },
  'chore-day'(el) { S.dialog.day = el.dataset.value; render(); },
  'save-chore'() {
    const d = S.dialog;
    S.dialog = null; render();
    write('/api/chores', { day: d.day, title: d.title.trim(), for: d.who === 'Anyone' ? null : d.who, from: S.me });
  },

  'close-dialog'(el, ev) {
    // A tap on the dim background closes it; a tap inside the dialog doesn't.
    if (el.classList.contains('scrim') && ev.target !== el) return;
    S.dialog = null; render();
  },

  'memo-to'(el) { S.memoTo = el.dataset.value; render(); },
  'send-memo'() {
    if (!S.memoBody.trim() || S.dialog) return;
    if (!isEveryone(S.memoTo)) return sendMemo();
    S.dialog = { type: 'confirm-memo' };
    render();
    document.querySelector('.memo-confirm .btn-text')?.focus();
  },
  'confirm-memo'() {
    if (S.dialog?.type !== 'confirm-memo') return;
    S.dialog = null;
    sendMemo();
  },

  'push-on'() { enablePush(); },
  'push-later'() { store.set(PUSH_HIDE_KEY, String(Date.now())); render(); },

  settings() { S.dialog = { type: 'settings' }; render(); },
  theme(el) { S.theme = el.dataset.value; store.set('theme', S.theme); applyTheme(); render(); },
};

function focusSoon(id) {
  setTimeout(() => { const el = document.getElementById(id); if (el) el.focus(); }, 50);
}

function blocksTabSwipe(target) {
  if (target.closest('input, textarea, select, [role="slider"], dialog, [role="dialog"], .scrim')) return true;
  for (let el = target; el; el = el.parentElement) {
    if (el.clientWidth && el.scrollWidth > el.clientWidth) return true;
  }
  return false;
}

let swipeStart = null;
document.addEventListener('touchstart', (ev) => {
  swipeStart = null;
  if (!S.token || !S.me || S.dialog || ev.touches.length !== 1 || blocksTabSwipe(ev.target)) return;
  const { clientX, clientY, identifier } = ev.touches[0];
  swipeStart = { clientX, clientY, identifier, tab: S.tab };
}, { passive: true });

document.addEventListener('touchmove', (ev) => {
  if (!swipeStart) return;
  const touch = ev.touches[0];
  // Once a scroll starts, drifting sideways cannot turn it into a tab switch.
  if (ev.touches.length !== 1 || Math.abs(touch.clientY - swipeStart.clientY) >
      Math.max(12, Math.abs(touch.clientX - swipeStart.clientX))) swipeStart = null;
}, { passive: true });

document.addEventListener('touchcancel', () => { swipeStart = null; });
document.addEventListener('touchend', (ev) => {
  const start = swipeStart;
  swipeStart = null;
  if (!start || S.dialog || S.tab !== start.tab || ev.touches.length) return;
  const touch = ev.changedTouches[0];
  if (!touch || touch.identifier !== start.identifier) return;
  const dx = touch.clientX - start.clientX, dy = touch.clientY - start.clientY;
  if (Math.abs(dx) < 64 || Math.abs(dx) <= Math.abs(dy) * 1.5) return;
  const tabs = navTabs();
  const index = tabs.findIndex(t => t.id === S.tab);
  const next = tabs[index + (dx < 0 ? 1 : -1)];
  if (index >= 0 && next) selectTab(next.id);
}, { passive: true });

document.addEventListener('click', (ev) => {
  const el = ev.target.closest('[data-action]');
  if (el && actions[el.dataset.action]) actions[el.dataset.action](el, ev);
});

document.addEventListener('input', (ev) => {
  const t = ev.target;
  if (t.id === 'shop-name' || t.id === 'shop-note') {
    S[t.id === 'shop-name' ? 'shopName' : 'shopNote'] = t.value;
    const btn = document.querySelector('[data-action="shop-add"]');
    if (btn) btn.disabled = !S.shopName.trim();
  } else if (t.id === 'memo-body') {
    S.memoBody = t.value;
    const btn = document.querySelector('[data-action="send-memo"]');
    if (btn) btn.disabled = !S.memoBody.trim();
  } else if (S.dialog && (t.id === 'meal' || t.id === 'chore-title')) {
    S.dialog[t.id === 'meal' ? 'meal' : 'title'] = t.value;
    const btn = document.querySelector('.dialog .btn');
    if (btn) btn.disabled = !t.value.trim();
  }
});

// The slider and colour picker tell the light once they're let go.
document.addEventListener('change', (ev) => {
  const t = ev.target;
  if (!t.dataset.light) return;
  if (t.type === 'range') {
    const brightness = Number(t.value);
    setLight(t.dataset.light, { brightness }, { brightness });
  } else if (t.type === 'color') {
    setLight(t.dataset.light, { color: t.value }, { mode: 'colour', color: t.value });
  }
});

document.addEventListener('keydown', (ev) => {
  if (ev.key === 'Escape' && S.dialog) { S.dialog = null; render(); }
  if (ev.key === 'Enter' && (ev.target.id === 'shop-name' || ev.target.id === 'shop-note')) actions['shop-add']();
  if (ev.key === 'Enter' && S.dialog && ev.target.tagName === 'INPUT' && ev.target.closest('.dialog')) {
    const btn = document.querySelector('.dialog .btn');
    if (btn && !btn.disabled) btn.click();
  }
});

document.addEventListener('submit', async (ev) => {
  if (ev.target.dataset.form !== 'login') return;
  ev.preventDefault();
  const passcode = document.getElementById('passcode').value;
  try {
    const resp = await fetch('/api/login', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ passcode }),
    });
    const data = await resp.json().catch(() => ({}));
    if (!resp.ok) throw new Error(data.error || 'Could not sign in');
    S.token = data.token; store.set('token', S.token); S.loginError = '';
    render(); refresh(); loadWeather(); loadLights(); loadShopping(); syncPush();
  } catch (e) {
    S.loginError = e.message; render();
  }
});

// ---------- snackbar ----------

let snackTimer = null;
function snack(text) {
  const el = document.getElementById('snackbar');
  el.textContent = text;
  el.classList.add('show');
  clearTimeout(snackTimer);
  snackTimer = setTimeout(() => el.classList.remove('show'), 3500);
}

// ---------- memo alerts (Web Push) ----------

const isIOS = /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
const standalone = window.matchMedia('(display-mode: standalone)').matches || navigator.standalone === true;

const PUSH_HIDE_KEY = 'pushHiddenAt';
const PUSH_HIDE_MS = 30 * 24 * 60 * 60 * 1000;
function pushHidden() {
  const t = Number(store.get(PUSH_HIDE_KEY));
  return t > 0 && Date.now() - t < PUSH_HIDE_MS;
}

function pushBanner() {
  if (pushHidden()) return '';
  if (S.push === 'install') {
    return `<div class="memo-banner">${svg('memos')}<div class="body">
      <span class="meta">Get memo alerts</span>
      <span>Tap the Share button, then <b>Add to Home Screen</b>. Open Family Hub from there to turn on alerts.</span>
      <div class="actions"><button class="btn round" data-action="push-later">Not now</button></div>
    </div></div>`;
  }
  if (S.push === 'ask') {
    return `<div class="memo-banner">${svg('memos')}<div class="body">
      <span class="meta">Memo alerts are off</span>
      <span>Get a notification when someone sends you a memo, and a summary at 7am.</span>
      <div class="actions"><button class="btn round" data-action="push-on">Turn on alerts</button><button class="btn round" data-action="push-later">Not now</button></div>
    </div></div>`;
  }
  return '';
}

async function pushRegistration() {
  if (!('serviceWorker' in navigator)) return null;
  return navigator.serviceWorker.ready;
}

// Works out which banner to show, and re-sends an existing subscription so
// the server always knows whose phone it is.
async function syncPush() {
  const supported = 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window;
  if (!supported) S.push = isIOS && !standalone ? 'install' : 'unsupported';
  else if (Notification.permission === 'denied') S.push = 'denied';
  else {
    const reg = await pushRegistration();
    const sub = reg && await reg.pushManager.getSubscription();
    S.push = sub ? 'on' : 'ask';
    if (sub && S.token && S.me) api('/api/push/subscribe', { person: S.me, subscription: sub.toJSON() }).catch(() => {});
  }
  render();
}

async function enablePush() {
  try {
    // Must come straight from the tap, or iOS refuses.
    const perm = await Notification.requestPermission();
    if (perm !== 'granted') { S.push = perm === 'denied' ? 'denied' : 'ask'; render(); return; }
    const reg = await pushRegistration();
    const { key } = await api('/api/push/key');
    const sub = await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: b64ToBytes(key) });
    await api('/api/push/subscribe', { person: S.me, subscription: sub.toJSON() });
    S.push = 'on'; render();
    snack('Memo alerts are on');
  } catch (e) {
    snack(`Couldn't turn on alerts: ${e.message}`);
  }
}

function b64ToBytes(s) {
  const b = atob(s.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (s.length % 4)) % 4));
  return Uint8Array.from(b, (c) => c.charCodeAt(0));
}

// ---------- start ----------

S.tab = startTab();

if ('serviceWorker' in navigator) {
  navigator.serviceWorker.register('/sw.js').catch(() => {});
  navigator.serviceWorker.addEventListener('message', (ev) => {
    if (ev.data && ev.data.open) {
      const tab = new URL(ev.data.open, location.href).searchParams.get('tab');
      if (tab && TABS.some((t) => t.id === tab)) { S.tab = tab; render(); loadLights(); loadShopping(); }
    }
    refresh();
  });
}

document.addEventListener('visibilitychange', () => { if (!document.hidden) { refresh(); loadWeather(); loadLights(); loadShopping(); } });
setInterval(() => { if (!document.hidden && !S.dialog) { refresh(); loadLights(); loadShopping(); } }, REFRESH_MS);
setInterval(() => { if (!document.hidden) loadWeather(); }, 5 * 60 * 1000);

render();
refresh();
loadWeather();
loadLights();
loadShopping();
syncPush();
