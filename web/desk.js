// All text comes from other websites or the AI. It is only ever added as text nodes, never as HTML.

const $ = id => document.getElementById(id);
const main = $('main'), bar = $('bar'), sheet = $('sheet'), scrim = $('scrim'), toast = $('toast');

function h(tag, props, ...children) {
  const el = document.createElement(tag);
  for (const [name, value] of Object.entries(props ?? {})) {
    if (value === undefined || value === null || value === false) continue;
    if (name === 'onpress') { el.addEventListener('click', press(value)); el.dataset.words = ''; }
    else if (name.startsWith('on')) el.addEventListener(name.slice(2), value);
    else if (name === 'style') Object.assign(el.style, value);
    else if (name === 'key') el.dataset.key = value;
    else el.setAttribute(name, value === true ? '' : value);
  }
  el.append(...children.flat(3).filter(c => c !== null && c !== undefined && c !== false && c !== ''));
  return el;
}
/** For buttons made of text worth reading. A double-click or a drag selects words, to copy them or look them up, so a click waits a moment before it counts. */
const press = run => event => {
  clearTimeout(press.timer);
  if (!event.detail) return run(); // From the keyboard.
  if (event.detail === 1 && getSelection().isCollapsed) press.timer = setTimeout(() => { if (getSelection().isCollapsed) run(); }, 280);
};
for (const type of ['mousedown', 'keydown']) document.addEventListener(type, () => clearTimeout(press.timer), true); // Whatever the reader does next replaces a click that has not counted yet.
const web = url => /^https?:\/\//i.test(url ?? '') ? url : null;
const outside = (url, text, cls) => web(url) ? h('a', {href: url, target: '_blank', rel: 'noopener noreferrer', class: cls}, text) : h('span', {class: cls}, text);

const prefix = '/api/v1/';
const submissions = new Map();
let account, stream = null, leaving = false;
const changes = typeof BroadcastChannel === 'function' ? new BroadcastChannel('parallax-session') : null;
function leave() {
  if (leaving) return;
  leaving = true;
  stream?.close();
  document.title = 'Parallax';
  document.body.replaceChildren();
  location.replace('/sign-in.html');
}
async function api(path, body) {
  const retry = (path === 'save' || path.endsWith('/ask'));
  const key = retry && JSON.stringify([path, body]);
  if (retry) {
    const previous = submissions.get(key);
    const requestId = previous?.id ?? crypto.randomUUID();
    if (previous && Date.now() - previous.at >= 7 * 86400000) {
      submissions.delete(key);
      throw new Error('The retry window ended. Check the desk before submitting again.');
    }
    if (!previous) submissions.set(key, {id: requestId, at: Date.now()});
    body = {...body, requestId};
  }
  const options = body === undefined ? {} : {method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(body)};
  if (account?.session && path !== 'me') options.headers = {...options.headers, 'X-Parallax-Session': account.session};
  let response, data;
  for (let attempt = 0; ; attempt++) {
    try {
      response = await fetch(prefix + path, options);
      if (response.status === 401) break;
      data = await response.json();
      break;
    } catch {
      if (!retry || attempt) throw new Error('Can’t reach the desk. Check the connection and try again.');
    }
  }
  if (response.status === 401 || data?.code === 'session_changed' || (path === 'me' && account && data.session !== account.session)) {
    leave();
    return new Promise(() => {}); // Navigation is underway. Discard pending UI work.
  }
  if (retry && (response.ok || response.status < 500)) submissions.delete(key);
  if (!response.ok) throw Object.assign(new Error(data.error || 'That did not work.'), {code: response.status});
  return data;
}

// Dates

const day = new Intl.DateTimeFormat('en-GB', {day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC'});
const month = new Intl.DateTimeFormat('en-GB', {month: 'short', year: 'numeric', timeZone: 'UTC'});
function date(value) {
  if (!value) return '';
  if (value.length === 4) return value;
  if (value.length === 7) return month.format(new Date(value + '-01T00:00:00Z'));
  return day.format(new Date(value.slice(0, 10) + 'T00:00:00Z'));
}
const problemText = item => item.problemCode === 'limit_reached' && item.retryAt
  ? 'Usage limit reached. Work resumes ' + until(item.retryAt) + '.' : localTimes(item.problem);
const plural = (n, one, many = one + 's') => `${n} ${n === 1 ? one : many}`;
function ago(at) {
  const minutes = Math.round((Date.now() - at) / 60000);
  if (minutes < 1) return 'just now';
  if (minutes < 60) return plural(minutes, 'minute') + ' ago';
  if (minutes < 1440) return plural(Math.round(minutes / 60), 'hour') + ' ago';
  return plural(Math.round(minutes / 1440), 'day') + ' ago';
}
function since(at) {
  const then = new Date(at), midnight = new Date().setHours(0, 0, 0, 0);
  if (at >= midnight) return 'since ' + then.toLocaleTimeString('en-GB', {hour: '2-digit', minute: '2-digit'});
  if (at >= midnight - 86400000) return 'since yesterday';
  if (at >= midnight - 6 * 86400000) return 'since ' + then.toLocaleDateString('en-GB', {weekday: 'long'});
  return 'since ' + then.toLocaleDateString('en-GB', {day: 'numeric', month: 'long'});
}
const until = at => at - Date.now() < 3600000 ? 'within the hour' : at - Date.now() < 86400000 ? 'in ' + plural(Math.round((at - Date.now()) / 3600000), 'hour') : 'in ' + plural(Math.round((at - Date.now()) / 86400000), 'day');
// The server writes times in problems as ISO, so that they are shown in the reader's own time zone.
const localTimes = text => (text ?? '').replace(/\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(\.\d+)?Z/g, t => new Date(t).toLocaleString('en-GB', {weekday: 'short', hour: '2-digit', minute: '2-digit'}));

// State

const shared = new URLSearchParams(location.search);
const sharedText = (shared.get('url') || shared.get('text') || '').trim();
if (shared.has('url') || shared.has('text')) history.replaceState(null, '', '/');
try {
  account = await api('me');
} catch {
  main.replaceChildren(h('p', {role: 'alert'}, 'Couldn’t open Parallax. ', h('button', {class: 'link', onclick: () => location.reload()}, 'Retry')));
  await new Promise(() => {});
}
if (account.session) {
  changes?.addEventListener('message', () => api('me').catch(() => {}));
  changes?.postMessage('check');
  setTimeout(leave, Math.max(0, account.expires - Date.now()));
  addEventListener('pagehide', () => { document.body.hidden = true; stream?.close(); });
  addEventListener('pageshow', event => { if (event.persisted) location.reload(); });
}
const preference = account.session ? 'desk-' + account.id + '-' : 'desk-';
const memory = {get: k => { try { return localStorage.getItem(preference + k); } catch { return null; } }, set: (k, v) => { try { localStorage.setItem(preference + k, v); } catch {} }};

let desk = null, story = null, visit = null, layout = 'overview', followed = null, filter = '', draft = sharedText, notice = '';
const narrow = matchMedia('(max-width: 800px)');
narrow.addEventListener('change', () => {
  if (!story) return;
  if ($('ask-body')) shut();
  drawStory();
});
const expanded = new Set();
const questions = new Map(); // The question being typed, by story.
const unsent = new Map(); // Text pasted for a closed page, kept until it is used.
const route = () => /^#\/story\/([\w-]+)$/.exec(location.hash)?.[1] ?? null;

function say(text, action, run) {
  if (sheet.open) {
    // The open panel covers the page, so its messages belong inside it.
    const note = sheet.querySelector('[role=alert]') ?? sheet.appendChild(h('p', {class: 'error s', role: 'alert', style: {marginTop: '16px'}}));
    note.textContent = text; note.scrollIntoView({block: 'nearest'}); return;
  }
  toast.hidden = false;
  toast.replaceChildren(h('span', null, text), action ? h('button', {class: 'link', onclick: () => { toast.hidden = true; run(); }}, action) : '');
  clearTimeout(say.timer); say.timer = setTimeout(() => { toast.hidden = true; }, action ? 9000 : 5000);
}
const attempt = run => async (...args) => { try { return await run(...args); } catch (error) { say(error.message); } };

/** Redraws a part of the page without moving the reader's focus. */
function draw(target, ...children) {
  const old = target.contains(document.activeElement) ? document.activeElement : null, key = old?.dataset.key, caret = key === 'ask' ? [old.selectionStart, old.selectionEnd] : null;
  target.replaceChildren(...children.flat(3).filter(Boolean));
  const now = key ? target.querySelector(`[data-key="${CSS.escape(key)}"]`) : null;
  now?.focus({preventScroll: true});
  if (now && caret) now.setSelectionRange(...caret);
}
// The question box keeps its text and caret, so an answer can appear while the next question is typed. An accent half typed cannot be kept.
let composing = false;
addEventListener('compositionstart', () => { composing = true; }); addEventListener('compositionend', () => { composing = false; if (route()) soon(); });
const typing = () => composing || main.contains(document.activeElement) && /^(INPUT|TEXTAREA)$/.test(document.activeElement.tagName) && document.activeElement.value !== '' && !['ask', 'ask-web'].includes(document.activeElement.dataset.key);
// Redrawing would take away a selection, and with it the card of a dictionary extension.
const selecting = () => !getSelection().isCollapsed && (main.contains(getSelection().anchorNode) || $('ask-body')?.contains(getSelection().anchorNode));
let stale = false;
document.addEventListener('selectionchange', () => { if (stale && !selecting()) { stale = false; setTimeout(soon, 500); } }); // Later, because this can be the first click of the next double-click.
document.addEventListener('mousedown', e => { const button = e.target.closest?.('button'); if (button && !('words' in button.dataset)) getSelection().removeAllRanges(); });

let latest = 0;
const load = attempt(async () => {
  // Several things ask for a reload. Only the newest request may change the page.
  const id = route(), mine = ++latest;
  if (id) {
    const next = await api('story/' + id).catch(error => {
      // Undone, or removed in another tab.
      if (error.code === 404 && route() === id) location.hash = '#/';
      throw error;
    });
    if (route() !== id || mine !== latest) return;
    if (visit?.id !== id) {
      // What is new stays yellow for this whole visit, even though the story is marked as seen at once.
      visit = {id, tab: 'overview', since: Math.max(next.seenAt, next.builtAt), open: new Set()}; followed = null; expanded.clear();
      main.focus({preventScroll: true}); scrollTo(0, 0);
    }
    // What the first build found is not an update, even if the reader looked in while it was running.
    visit.since = Math.max(visit.since, next.builtAt);
    if (!next.positions.some(p => p.id === followed)) followed = null;
    story = next; document.title = next.headline + ' · Parallax';
    const shown = !selecting() && !typing();
    if (shown) drawStory(); else stale = selecting();
    // An update that arrives in a background tab or behind an open panel has not been seen yet.
    if (shown && !document.hidden && !sheet.open && (next.fresh || !next.seenAt)) await api(`story/${id}/seen`, {at: next.at});
  } else {
    visit = null; story = null;
    const next = await api('desk');
    if (route() || mine !== latest) return;
    desk = next; document.title = 'Parallax'; drawDesk();
  }
});
let pending = 0;
const soon = () => { clearTimeout(pending); pending = setTimeout(load, 150); };

const logo = () => {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  for (const [k, v] of Object.entries({viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor', 'stroke-width': 2, 'aria-hidden': 'true'})) svg.setAttribute(k, v);
  for (const [d, fill] of [['M2 8h14v14H2z'], ['M8 2h14v14H8z'], ['M8 8h8v8H8z', 'currentColor']]) {
    const path = document.createElementNS('http://www.w3.org/2000/svg', 'path'); path.setAttribute('d', d); if (fill) path.setAttribute('fill', fill); svg.append(path);
  }
  return h('span', {class: 'logo'}, svg);
};

// Desk

const save = attempt(async text => {
  text = text.trim();
  if (!text) return;
  const {saved} = await api('save', {text});
  // The reader may already be typing the next link.
  if (draft.trim() === text) draft = '';
  if (saved.length === 1 && !saved[0].new) { location.hash = '#/story/' + saved[0].id; return; }
  const fresh = saved.filter(s => s.new).map(s => s.id);
  await load();
  say(fresh.length === saved.length ? `Saved ${plural(saved.length, 'story', 'stories')}.` : `Saved ${fresh.length}. The rest were already on your desk.`, 'Undo', attempt(async () => {
    for (const id of fresh) await api(`story/${id}/delete`, {});
    await load();
  }));
});

// Removing asks nothing first, so Undo brings back every story removed while its message was still showing.
let removed = [];
const remove = attempt(async id => {
  await api(`story/${id}/delete`, {});
  removed = toast.hidden || !toast.querySelector('[data-removed]') ? [id] : [...removed, id];
  const ids = removed, keys = [...main.querySelectorAll('.row [data-key^=remove]')].map(b => b.dataset.key), at = keys.indexOf('remove' + id);
  say(ids.length === 1 ? 'Story removed.' : `${ids.length} stories removed.`, 'Undo', attempt(async () => { for (const one of ids) await api(`story/${one}/restore`, {}); await load(); }));
  toast.firstChild.dataset.removed = '';
  if (route() === id) { location.hash = '#/'; return; }
  await load();
  // The button that had the focus is gone, so the focus moves to the next story.
  if (document.activeElement === document.body) (main.querySelector(`[data-key="${keys[at + 1] ?? keys[at - 1]}"]`) ?? $('field'))?.focus({preventScroll: true});
});

function strip(marks) {
  const time = m => Date.parse(m.date.length === 4 ? m.date + '-07-01' : m.date.length === 7 ? m.date + '-15' : m.date);
  const sorted = marks.map(m => ({...m, at: time(m)})).sort((a, b) => a.at - b.at).slice(-14);
  if (!sorted.length) return h('div');
  // Years of background would squeeze this month into one dot, so distance grows with the square root of the time between events.
  const steps = sorted.map((m, i) => i ? Math.sqrt((m.at - sorted[i - 1].at) / 86400000) : 0);
  // Events on the same day still need room for a separate dot.
  const spare = steps.reduce((a, b) => a + b, 0), least = 5, scale = spare ? (94 - least * (sorted.length - 1)) / spare : 0;
  const gaps = steps.map((g, i) => i ? least + g * scale : 0), total = 94;
  let at = 0;
  return h('div', {class: 'strip', role: 'img', 'aria-label': plural(sorted.length, 'event') + ' in time'}, sorted.map((m, i) => {
    at += gaps[i];
    return h('i', {class: m.new ? 'n' : m.planned ? 'f' : '', style: {left: 3 + at / total * 94 + '%'}});
  }));
}
const quiet = r => Math.floor((Date.now() - (r.newsAt || r.savedAt)) / 86400000);
function row(r) {
  const status = r.needsText ? h('span', null, 'Needs the text. Open the story to paste it.')
    : r.doing ? [h('div', {class: 'work'}, h('i')), r.doing + '. ' + (r.waiting ? plural(r.waiting, 'page') + ' left. ' : '') + (r.events ? 'The timeline is ready.' : '')]
    : [r.split.length ? h('div', {class: 'split', role: 'img', 'aria-label': 'Sources by position: ' + r.split.join(', ')}, r.split.map((n, i) => n ? h('i', {class: 'p' + i, style: {flex: n}}) : '')) : '',
      r.fresh ? h('span', {class: 'fresh'}, `${r.fresh} new ${since(r.seenAt)}`)
        : r.problem ? h('span', null, problemText(r))
        : h('span', {class: 'mute'}, plural(r.sources, 'source') + (r.split.length ? '. ' : ', no opposing position found. ') + (!r.following ? 'Not following.' : quiet(r) >= 1 ? `No change for ${plural(quiet(r), 'day')}.` : 'Up to date.'))];
  return h('div', {class: 'row'},
    h('div', null, h('h4', null, h('a', {href: '#/story/' + r.id, key: 'row' + r.id}, r.headline)), h('small', {class: 'mute'}, `${r.origin}, saved ${ago(r.savedAt)} · `,
      // The next story moves up under the pointer, so the second half of a double-click must not remove it too.
      h('button', {class: 'link', key: 'remove' + r.id, 'aria-label': 'Remove ' + r.headline, onclick: e => { if (e.detail < 2) remove(r.id); }}, 'Remove'))),
    strip(r.marks), h('div', {class: 's'}, status));
}
function drawDesk() {
  draw(bar, logo(), h('b', null, 'Desk'), h('span', {class: 'sp'}),
    desk.rows.length > 5 ? h('button', {key: 'search', class: 'mute', onclick: () => { filter = filter ? '' : ' '; drawDesk(); $('filter')?.focus(); }}, 'Search') : '',
    h('button', {key: 'settings', class: 'mute', onclick: openSettings}, 'Settings'));
  const field = h('input', {id: 'field', key: 'field', type: 'text', placeholder: 'Paste a link or some text', 'aria-label': 'Paste a link or some text', autocomplete: 'off', oninput: e => { draft = e.target.value; },
    onkeydown: e => { if (e.key === 'Enter') save(draft); },
    // A text field would join pasted lines, and several links on separate lines must stay apart.
    onpaste: e => { const text = e.clipboardData.getData('text'); if (/\n/.test(text.trim())) { e.preventDefault(); save(text); } }});
  field.value = draft;
  const words = filter.trim().toLowerCase();
  const rows = desk.rows.filter(r => (r.headline + ' ' + r.origin).toLowerCase().includes(words));
  let search = '';
  if (filter) { search = h('input', {id: 'filter', key: 'filter', type: 'search', 'aria-label': 'Search your stories', placeholder: 'Search your stories', oninput: e => { filter = e.target.value || ' '; drawDesk(); }}); search.value = filter.trimStart(); search = h('div', {class: 'add'}, search); }
  draw(main, h('div', {class: 'add'}, field, h('button', {class: 'btn', key: 'save', onclick: () => save(draft)}, 'Save')),
    desk.search ? '' : h('p', {class: 'error s'}, 'Search is unavailable. Check the Monid key on the server.'),
    search, rows.map(row),
    desk.rows.length ? (rows.length ? '' : h('p', {class: 'empty'}, 'No story matches.')) : h('div', {class: 'empty'}, h('h3', null, 'Paste a link and carry on reading'),
      h('p', null, 'Links to X, Reddit, Hacker News and articles all work. Press Ctrl V anywhere on this page. Several links at once become several stories.')));
}

// Story

function pasteBox(id, label, note, run) {
  const area = h('textarea', {'aria-label': label, placeholder: 'Paste text here', key: 'paste', oninput: () => unsent.set(id, area.value)});
  area.value = unsent.get(id) ?? '';
  return h('div', null, note ? h('p', {class: 's'}, note) : '', area, h('button', {class: 'btn', onclick: attempt(async () => { const text = area.value; area.value = ''; try { await run(text); unsent.delete(id); } catch (error) { area.value = text; throw error; } })}, 'Use this text'));
}
const slot = id => story.positions.findIndex(p => p.id === id);
const isNew = at => story.builtAt > 0 && visit.since > 0 && at > visit.since;

function saying(s) {
  const k = slot(s.position), position = story.positions[k];
  const dim = layout === 'timeline' && followed !== null && followed !== s.position;
  return h('button', {class: `say p${k}${s.site ? ' talk' : ''}${isNew(s.at) ? ' isnew' : ''}${dim ? ' dim' : ''}`, key: `say${s.id}-${s.position}-${s.passage.url}`, onpress: () => openSaying(s, position)},
    h('span', {class: 'tag'}, position.name),
    h('span', {class: 'quote'}, h('span', {class: 'hl'}, quoted(s.passage.quote))),
    h('span', {class: 'by'}, s.site ? [h('span', {class: 'chip'}, 'Discussion'), ` ${s.by}, ` + (s.count > 1 ? `one of ${s.count} making this point` : 'the only one making this point')] : s.by));
}
/** Marks where the quotation starts and ends without doubling marks the source already has. */
function quoted(text) {
  const plain = text.length > 420 ? text.slice(0, 419).trimEnd() + '…' : text;
  return /["“”«»]/.test(plain) ? plain : `“${plain}”`;
}
const when = e => e.date ? date(e.date) + (e.end ? ' to ' + date(e.end) : '') : e.planned ? 'Date not set' : 'Undated';

function event(e) {
  const all = followed === null ? e.sayings : [...e.sayings].sort((a, b) => (b.position === followed) - (a.position === followed));
  const count = {}, first = all.filter(s => (count[`${s.position} ${!!s.site}`] = (count[`${s.position} ${!!s.site}`] ?? 0) + 1) <= 1);
  const shown = expanded.has(e.id) ? all : first, rest = all.length - first.length;
  const dim = followed !== null && !e.sayings.some(s => s.position === followed);
  return h('div', {class: `${isNew(e.at) ? 'isnew ' : ''}${e.planned ? 'next ' : ''}${dim ? 'dim' : ''}`},
    h('div', {class: 'd'}, when(e), e.planned ? h('div', null, 'Planned') : !e.stated && !story.provisional ? h('div', null, 'Reported') : ''),
    h('div', {class: 'ev'},
      h('button', {key: 'event' + e.id, onpress: () => openEvent(e)}, h('b', null, h('span', {class: 'hl'}, e.title)), h('span', null, e.text)),
      e.saved ? h('span', {class: 'pin'}, story.seed.social ? 'You saved a post here' : 'You saved an article here') : '',
      h('div', {class: 'says'}, shown.map(saying)),
      rest > 0 ? h('button', {class: 'link more', key: 'more' + e.id, 'aria-expanded': String(expanded.has(e.id)), onclick: () => { expanded.has(e.id) ? expanded.delete(e.id) : expanded.add(e.id); drawStory(); }}, expanded.has(e.id) ? 'Show fewer quotes' : plural(rest, 'more quote')) : ''));
}
function timeline() {
  const spine = h('div', {class: 'spine'}, story.events.map(event));
  if (!story.positions.length) return spine;
  return h('div', {class: 'both'}, h('aside', null, h('h3', null, 'Points of view'), story.positions.map((p, k) =>
    h('button', {class: `pv p${k}`, key: 'pv' + p.id, 'aria-pressed': String(followed === p.id), onpress: () => { followed = followed === p.id ? null : p.id; drawStory(); }},
      h('b', null, h('i', {class: 'dot'}), p.name), h('span', {class: 'st'}, p.summary), h('span', {class: 'mute'}, plural(p.sources, 'source')),
      p.comments ? h('span', {class: 'mute'}, h('i', {class: 'bub'}), plural(p.comments, 'comment')) : '')),
    h('small', {class: 'mute', role: 'status'}, followed === null ? 'Select one to follow it through time.' : 'Select it again to show everyone.')), spine);
}
function positions() {
  return [h('p', {class: 'ask'}, story.question), h('div', {class: 'cols n' + story.positions.length}, story.positions.map((p, k) =>
    h('div', {class: `pos p${k}`}, h('header', null, h('b', null, p.name), h('small', null, plural(p.sources, 'source') + (p.comments ? `, plus ${plural(p.comments, 'comment')}` : ''))),
      h('div', null, h('p', null, p.summary), p.holders ? h('small', {class: 'mute'}, p.holders) : '', p.sayings.map(saying)))))];
}
const notes = (title, list) => list.length ? h('div', null, h('h3', null, title), h('ul', null, list.map((n, i) => h('li', null, h('button', {key: title + i, onpress: () => openPassages(n.text, n.passages)}, n.text))))) : '';
function facts() {
  const parts = [];
  if (story.agreed.length || story.open.length) parts.push(h('div', {class: 'agree'}, notes('They agree', story.agreed), notes('Still unanswered', story.open)));
  return [...parts, conflicts()];
}
function conflicts() {
  return story.conflicts.length ? h('div', {class: 'facts'}, h('h3', null, 'Sources give different facts'), story.conflicts.map((c, i) => h('div', null, h('p', null, c.about),
    h('div', {class: 'vs'}, [[c.first, c.firstPassage], [c.second, c.secondPassage]].map(([value, p], j) => h('button', {key: `conflict${i}${j}`, onpress: () => openPassages(c.about, [p])},
      h('strong', null, value), h('span', {class: 'quote'}, quoted(p.quote)), h('br'), h('small', {class: 'mute'}, p.publisher)))), c.note ? h('p', {class: 's mute'}, c.note) : ''))) : '';
}
let allowWeb = memory.get('ask-web') !== 'off';
function asked(q) {
  const webCount = new Set(q.points.filter(p => p.web).flatMap(p => p.passages.map(r => r.url))).size;
  const checked = (q.read ? `Checked ${plural(q.read, 'story source')}. ` : '') + (webCount ? `Cited ${plural(webCount, 'web source')}. ` : '');
  const status = q.webStatus === 'searching' ? 'Searching the web for missing details…' : q.points.length ? 'Asking again…' : 'Looking for the answer in this story’s sources…';
  const act = (action, label) => h('button', {class: 'link', key: action + q.id, onclick: attempt(async () => { await api(`story/${story.id}/${action}`, {question: q.id, ...(action === 'again' && allowWeb ? {allowWeb} : {})});
    // This button is about to go, so the focus moves to what stays.
    document.querySelector(`[data-key="${action === 'again' ? 'asked' + q.id : 'ask'}"]`)?.focus({preventScroll: true}); load(); })}, label);
  const box = h('details', {class: 'asked'}, h('summary', {key: 'asked' + q.id}, h('b', null, q.text)),
    q.points.length ? h('ul', null, q.points.map((p, i) => h('li', null, h('button', {key: `point${q.id}-${i}`, onpress: () => openPoint(p)},
      p.web ? [h('span', {class: 'chip'}, 'From the web'), ' '] : '', h('span', null, p.text),
      h('span', {class: 'quote'}, quoted(p.passages[0].quote)),
      h('small', {class: 'mute'}, p.discussion ? [h('span', {class: 'chip'}, 'Discussion'), ' '] : '', [p.passages[0].publisher, date(p.passages[0].date)].filter(Boolean).join(', ') + (p.passages.length > 1 ? `, and ${plural(p.passages.length - 1, 'more quote')}` : '')))))) : '',
    q.waiting ? h('div', {class: 's', role: 'status'}, h('div', {class: 'work'}, h('i')), status)
      : [q.problem ? h('p', {class: 'error s'}, localTimes(q.problem)) : '',
        q.missing ? h('p', null, h('span', {class: 'mute'}, q.webStatus ? 'Still unknown — ' : 'Not in the sources — '), q.missing) : !q.points.length && !q.problem ? h('p', null, 'Parallax found no answer in what it has read.') : '',
        q.webStatus === 'empty' ? h('p', {class: 's mute'}, 'The web search found no additional evidence.') : '',
        q.webStatus === 'unavailable' ? h('p', {class: 's mute'}, 'Parallax couldn’t check the web this time.') : '',
        h('p', {class: 's mute'}, q.answeredAt ? `Answered ${ago(q.answeredAt)}. ` + checked + (q.newer ? `${plural(q.newer, 'source')} read since then. ` : '') : '', act('again', 'Ask again'), ' ', act('forget', 'Remove'))]);
  box.open = visit.open.has(q.id); box.addEventListener('toggle', () => { box.open ? visit.open.add(q.id) : visit.open.delete(q.id); });
  return box;
}
let sending = ''; // A double-click or a held Enter must not ask twice.
function ask(inSheet = false) {
  const s = story, list = [...s.asked].reverse(), some = s.sources.some(x => x.state === 'READ') || s.threads.length > 0;
  if (!some && !list.length) return '';
  const send = attempt(async () => {
    const question = field.value.trim();
    if (!question) return field.focus();
    if (sending === s.id + question) return;
    sending = s.id + question;
    const next = await api(`story/${s.id}/ask`, {question, ...(allowWeb ? {allowWeb} : {})}).finally(() => { sending = ''; });
    if (questions.get(s.id)?.trim() === question) questions.delete(s.id);
    if (visit?.id === s.id) visit.open.add(next.questionId);
    const now = visit?.id === s.id ? document.querySelector('[data-key=ask]') : null; if (now?.value.trim() === question) now.value = '';
    load();
  });
  const field = h('input', {key: 'ask', type: 'text', maxlength: 500, placeholder: 'Ask a question…', 'aria-label': 'Ask about this story', autocomplete: 'off', oninput: () => questions.set(s.id, field.value),
    onkeydown: e => { if (e.key === 'Enter' && !e.isComposing) send(); }});
  field.value = questions.get(s.id) ?? '';
  const few = expanded.has('asked') ? list : list.filter((q, i) => i < 3 || q.waiting || visit.open.has(q.id)), rest = list.length - few.length;
  const prompts = ['What changed most recently?', s.question || 'Where do the sources disagree?', 'What’s still unclear?'];
  return h('div', {class: 'asks'},
    !inSheet ? h('h3', null, icon('discussion'), 'Ask about this story') : '',
    some ? h('div', {class: 'add'}, field, h('button', {class: 'btn', 'aria-label': 'Ask', key: 'asking', onclick: send}, icon('send'))) : '',
    some ? h('label', {class: 'ask-web s'}, h('input', {key: 'ask-web', type: 'checkbox', checked: allowWeb, onchange: e => {
      allowWeb = e.target.checked; memory.set('ask-web', allowWeb ? 'on' : 'off');
    }}), 'Search the web if needed') : '',
    some && !list.length ? prompts.map((text, i) => h('button', {class: 'suggest', key: 'suggest' + i, onclick: () => {
      field.value = text.slice(0, field.maxLength); questions.set(s.id, field.value); field.focus();
    }}, text, icon('down'))) : '',
    few.map(asked),
    rest ? h('button', {class: 'link s', key: 'earlier', onclick: () => { expanded.add('asked'); drawStory(); }}, plural(rest, 'earlier question')) : '');
}
const reasons = {READ: '', WAITING: 'Not read yet', COPY: 'Copy', OFF_TOPIC: 'Not used', LIMITED: 'Locked', FAILED: 'Could not be opened'};
function sources() {
  const by = state => story.sources.filter(s => s.state === state).length, read = by('READ'), copies = by('COPY'), closed = by('FAILED') + by('LIMITED');
  const comments = story.threads.reduce((n, t) => n + t.read, 0);
  if (!story.sources.length && !story.threads.length) return '';
  const order = {READ: 0, WAITING: 1, COPY: 2, LIMITED: 3, FAILED: 4, OFF_TOPIC: 5};
  return h('div', {class: 'source-list'}, h('div', {class: 'source-counts'}, h('span', null, h('b', null, plural(read, 'source') + ' read')), comments ? h('span', {class: 'mute'}, `${plural(comments, 'comment')} in ${plural(story.threads.length, 'thread')}`) : '',
    copies ? h('span', {class: 'mute'}, `${copies} ${copies === 1 ? 'was a copy' : 'were copies'} of the same report`) : '', closed ? h('span', {class: 'mute'}, `${closed} could not be opened`) : ''),
    h('ul', {class: 'list s'}, [...story.sources].sort((a, b) => order[a.state] - order[b.state]).map(s => h('li', null, h('div', null, s.state === 'READ' ? h('b', {class: 'chip'}, sourceNumber(s.id)) : '', ' ', outside(s.url, s.title || s.url)),
      h('span', {class: 'mute'}, [s.publisher, date(s.date), s.origin === 'OFFICIAL' ? 'Official record' : '', s.reason].filter(Boolean).join(' · ')),
      h('span', {class: 'side mute'}, reasons[s.state], ['FAILED', 'LIMITED'].includes(s.state) ? [' ', h('button', {class: 'link', key: 'text' + s.id, onclick: () => openPaste(s)}, 'Paste its text')] : ''))),
      story.threads.map(t => h('li', null, outside(t.url, t.title || t.url), h('span', {class: 'mute'}, `${t.site} · ${t.read} of ${plural(t.total, 'comment')} read`), h('span', {class: 'side'}, h('span', {class: 'chip'}, 'Discussion'))))));
}

// Story navigation and overview. The same story snapshot drives every view.
const icons = {
  overview: 'M3 3h18v18H3zM3 9h18M10 9v12',
  timeline: 'M6 7v10M12 5h9m-9 7h6m-6 7h9M8 5a2 2 0 1 1-4 0 2 2 0 1 1 4 0M8 19a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
  positions: 'M16 12a7 7 0 1 1-14 0 7 7 0 1 1 14 0M22 12a7 7 0 1 1-14 0 7 7 0 1 1 14 0',
  discussion: 'M20 15V6a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h1v4l5-4h7a2 2 0 0 0 2-2ZM8 9h7m-7 4h4',
  sources: 'M4 4v16M8 4v16m4-14v14m3-15 5 14',
  history: 'M3 4v5h5m-5 0a9 9 0 1 1 .6 7M12 7v5l3 2',
  check: 'M4 12l5 5L20 6', down: 'M6 9l6 6 6-6', close: 'M6 6l12 12M18 6 6 18',
  send: 'M21 3 3 10l7 3 3 8 8-18ZM10 13 21 3',
  settings: 'M3 7h8m4 0h6M3 17h3m4 0h11M15 7a2 2 0 1 1-4 0 2 2 0 1 1 4 0M10 17a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
};
function icon(name) {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('class', 'glyph');
  const path = document.createElementNS(svg.namespaceURI, 'path');
  path.setAttribute('d', icons[name]);
  svg.append(path);
  return svg;
}

function switchTab(tab) {
  visit.tab = tab;
  drawStory();
  const active = $('tabs').querySelector('[aria-pressed=true]');
  active.focus({preventScroll: true});
  active.scrollIntoView({block: 'nearest', inline: 'nearest'});
}

// Use the same numbering in citations and the Sources tab for each snapshot.
let sourceNumbers;
const sourceNumber = id => sourceNumbers.get(id);
function citations(key, title, passages) {
  // Group by article, keeping all supporting sentences and their date/mention qualifiers.
  return [...new Set(passages.map(p => p.source))].map(id => {
    const n = sourceNumber(id);
    if (!n) return '';
    const group = passages.filter(p => p.source === id);
    return h('button', {class: 'cite', key: key + '-source-' + id, title: group[0].publisher,
      'aria-label': 'Source ' + n + ', ' + group[0].publisher, onclick: () => open(title, proof(group))}, n);
  });
}

function overview() {
  const s = story, summary = s.summary, blocks = [];
  const section = (title, body, action) => h('section', null,
    h('div', {class: 'section-title'}, h('h3', null, title), action), body);
  if (summary) {
    // A native button wraps as a single box, which strands citations on their own line.
    const show = () => openPassages(summary.text, summary.passages);
    const text = h('span', {class: 'sum', key: 'summary', role: 'button', tabindex: 0,
      title: 'Show the sentences behind this summary', onpress: show, onkeydown: e => {
        if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); show(); }
      }}, summary.text);
    blocks.push(section('What it’s about', h('p', {class: 'intro'}, text,
      citations('summary', summary.text, summary.passages))));
  } else if (s.seed.text) blocks.push(section('What you saved', original()));

  const developments = s.events.filter(e => !e.planned && e.passages.length).slice(0, 3);
  const plans = s.events.filter(e => e.planned && e.passages.length)
    .sort((a, b) => (a.date || '9999').localeCompare(b.date || '9999')).slice(0, 2);
  function items(title, list, showLink) {
    const full = h('button', {class: 'link s', key: 'full-' + title, onclick: () => switchTab('timeline')}, 'Full timeline');
    return section(title, list.map(e => h('div', {class: 'development' + (isNew(e.at) ? ' isnew' : '')},
      h('small', {class: 'mute'}, when(e), !e.stated && e.date && !e.planned && !s.provisional ? ' · Reported' : ''),
      h('div', null, h('button', {key: 'item' + e.id, onpress: () => openEvent(e)}, e.title),
        h('p', null, e.text, citations('item' + e.id, e.title, e.passages))))), showLink ? full : '');
  }
  // Provisional dates are publication dates, not dates of verified events.
  if (developments.length) {
    blocks.push(items(s.provisional ? 'Recent articles' : 'Latest developments', developments, true));
  }
  const factsSection = (title, list) => section(title, list.map((n, i) =>
    h('p', null, n.text, citations(title + i, n.text, n.passages))));
  if (s.agreed.length) blocks.push(factsSection('Where things stand', s.agreed));
  if (plans.length) blocks.push(items('Coming up', plans, !developments.length));
  if (s.open.length) blocks.push(factsSection('What’s still unclear', s.open));
  if (s.conflicts.length) blocks.push(conflicts());
  if (!s.doing && !s.needsText && s.builtAt && !developments.length && !summary && !plans.length) {
    blocks.push(h('p', {class: 'empty'}, sourceNumbers.size ? 'The pages found so far give no dates or events to show.'
      : 'No reporting on this was found yet.' + (s.positions.length ? ' These positions come from the discussion.' : s.following ? ' Parallax will keep looking.' : '')));
  }
  return h('article', {class: 'overview'}, blocks);
}

function original() {
  const seed = story.seed;
  const where = seed.social ? ' on ' + seed.site : '';
  return h('div', {class: 'seed'}, h('small', {class: 'mute'}, `The ${seed.social ? 'post' : seed.site === 'Pasted text' ? 'text' : 'article'} you saved ${ago(story.savedAt)}`),
    h('p', {class: 'quote'}, seed.social ? quoted(seed.text) : seed.text),
    h('small', null, [seed.author, where].join('') || '', seed.published ? ', ' + date(seed.published) + '. ' : seed.author ? '. ' : '', web(seed.url) ? outside(seed.url, 'Open original') : ''));
}

let recapClosed = memory.get('recap') === 'closed';
function catchup(events, quotes) {
  const count = events.length + quotes.length;
  if (!count && !visit.previous) return '';
  const title = count ? 'Since your last visit' : 'You’re caught up';
  const heading = [icon(count ? 'history' : 'check'), title];
  const closed = narrow.matches && recapClosed;
  const toggle = h('button', {class: 'recap-toggle', key: 'recap', 'aria-controls': 'updates', 'aria-expanded': String(!closed), onclick: () => {
    recapClosed = !closed;
    memory.set('recap', recapClosed ? 'closed' : 'open');
    drawStory();
  }}, heading, closed && count ? h('span', {class: 'badge'}, count) : '', icon('down'));
  const items = [
    ...events.map(e => h('button', {key: 'new-event' + e.id, onpress: () => openEvent(e)}, e.planned ? 'Planned · ' : '', e.title)),
    ...quotes.map((s, i) => h('button', {key: 'new-quote' + i, onpress: () => openSaying(s, story.positions[slot(s.position)])},
      s.site ? 'Discussion · ' : '', s.by, ' — ', quoted(s.passage.quote)))
  ];
  const more = items.length - 3;
  return h('section', {class: 'recap'}, h('h3', null, narrow.matches ? toggle : heading),
    h('div', {id: 'updates', hidden: closed},
      count ? items.slice(0, expanded.has('updates') ? undefined : 3) : h('p', null, 'All updates marked as read.'),
      more > 0 ? h('button', {class: 'link s', key: 'more-updates', onclick: () => {
        if (expanded.has('updates')) expanded.delete('updates'); else expanded.add('updates');
        drawStory();
      }}, expanded.has('updates') ? 'Show fewer' : plural(more, 'more update')) : '',
      h('div', {class: 'recap-actions'}, h('small', {class: 'mute'}, count ? plural(count, 'update') + ' ' + since(visit.since) : 'This visit'),
        h('button', {key: 'mark', onclick: () => {
          // The visible story is already synced as seen. Dismiss or restore this visit’s highlights only.
          if (count) { visit.previous = visit.since; visit.since = story.at; }
          else { visit.since = visit.previous; visit.previous = null; }
          drawStory();
        }}, count ? [icon('check'), 'Mark as read'] : 'Undo'))));
}

function discussion() {
  const comments = story.positions.flatMap(p => p.sayings.filter(s => s.site));
  return h('section', {class: 'discussion'}, h('h3', null, 'Discussion'),
    h('p', {class: 'mute'}, 'Comments show what people are saying. They never count as sources.'),
    comments.map(saying), h('ul', {class: 'list'}, story.threads.map(t => h('li', null,
      outside(t.url, t.title || t.url), h('small', {class: 'mute'}, `${t.site} · ${t.read} of ${plural(t.total, 'comment')} read`)))));
}

function drawStory() {
  const s = story, busy = !!s.doing;
  const tabs = {overview: 'Overview'};
  if (s.events.length) tabs.timeline = 'Timeline';
  if (s.positions.length) tabs.positions = 'Positions';
  if (s.threads.length) tabs.discussion = 'Discussion';
  if (s.sources.length || s.threads.length || s.seed.text) tabs.sources = 'Sources';
  layout = tabs[visit.tab] ? visit.tab : 'overview';
  const primary = layout === 'overview';
  sourceNumbers = new Map(s.sources.filter(x => x.state === 'READ').map((x, i) => [x.id, i + 1]));
  const canAsk = sourceNumbers.size || s.threads.length || s.asked.length;
  const dock = canAsk && (narrow.matches || !primary);
  const newEvents = s.events.filter(e => isNew(e.at));
  const newQuotes = s.positions.flatMap(p => p.sayings).filter(q => isNew(q.at));
  const fresh = newEvents.length + newQuotes.length;
  const button = ([tab, label]) => h('button', {key: 'layout' + tab, 'aria-pressed': String(layout === tab), onclick: () => switchTab(tab)}, icon(tab), label);
  const askButton = h('button', {key: 'open-ask', 'aria-haspopup': 'dialog', onclick: openAsk}, icon('discussion'), 'Ask about this story');
  const pages = {
    overview: () => h('div', {class: 'reading'}, overview(), h('aside', null, catchup(newEvents, newQuotes), canAsk && !dock ? ask() : '',
      s.summary && s.seed.text && !narrow.matches ? original() : '')),
    timeline: () => [h('p', {class: 'hint s mute'}, s.provisional ? 'These dates come from the pages Parallax has read.'
      : s.positions.length ? 'Newest first. Pick a point of view to follow it.' : 'Newest first. Select an event to see its sources.'),
      timeline(), s.positions.length ? conflicts() : facts()],
    positions: () => [positions(), facts()],
    discussion,
    sources: () => [s.seed.text ? original() : '', sources()]
  };
  draw(bar, h('a', {class: 'home', href: '#/', key: 'desk', 'aria-label': 'Parallax desk'}, logo(), 'Parallax',
    h('span', {class: 'my-desk'}, 'My desk')), h('span', {class: 'sp'}),
    h('button', {class: 'follow s', key: 'follow', 'aria-pressed': String(s.following), onclick: attempt(async () => { await api(`story/${s.id}/follow`, {on: !s.following}); load(); })},
      s.following ? [icon('check'), 'Following'] : 'Follow'),
    h('button', {key: 'settings', title: 'Settings', 'aria-label': 'Settings', onclick: openSettings}, icon('settings')));
  const read = sourceNumbers.size;
  const tabScroll = $('tabs')?.scrollLeft ?? 0;
  draw(main, h('div', {class: 'story' + (canAsk ? ' can-ask' : '')},
    h('header', {class: 'headline'}, h('div', null, h('div', {class: 'kicker'}, s.seed.site, ' · Saved ', ago(s.savedAt)),
      h('h1', null, s.headline), h('div', {class: 'story-meta s mute'},
        busy ? h('span', {role: 'status'}, s.doing + '…', s.waiting ? ' ' + plural(s.waiting, 'page') + ' to read' : '')
          : s.checkedAt ? h('span', null, icon('history'), 'Checked ' + ago(s.checkedAt)) : '',
        tabs.sources ? h('button', {key: 'source-count', onclick: () => switchTab('sources')}, icon('sources'), plural(read, 'source')) : '',
        busy || s.needsText ? '' : h('button', {key: 'check', onclick: attempt(async () => { await api(`story/${s.id}/refresh`, {}); load(); })}, 'Check now'),
        !primary && fresh ? h('span', {class: 'fresh'}, `${fresh} new ${since(visit.since)}`) : '')),
      h('div', {class: 'art'})),
    s.problem && !s.needsText ? h('p', {class: 'error s'}, problemText(s), ' ', h('button', {class: 'link', key: 'again', onclick: attempt(async () => { await api(`story/${s.id}/refresh`, {}); load(); })}, 'Try again')) : '',
    s.needsText ? h('div', null, h('h3', null, s.problem), pasteBox(s.id, 'Text of the saved page', 'Parallax will find the rest of the story from that text.', async text => { await api(`story/${s.id}/text`, {text}); document.activeElement?.blur(); load(); })) : '',
    h('nav', {id: 'tabs', 'aria-label': 'Story layout'}, Object.entries(tabs).map(button), dock && !narrow.matches ? askButton : ''),
    busy && !s.events.length ? h('div', {class: 'work'}, h('i')) : '',
    pages[layout](),
    dock && narrow.matches ? h('div', {class: 'ask-dock'}, askButton) : '',
    h('div', {class: 'story-foot s mute'}, !busy && s.nextCheck && s.following && s.builtAt ? h('span', null, `Next check ${until(s.nextCheck)}.`) : '',
      h('button', {class: 'link', key: 'remove', onclick: () => remove(s.id)}, 'Remove this story'))));
  $('tabs').scrollLeft = tabScroll;
  if ($('ask-body')) draw($('ask-body'), ask(true));
}

// Panel

let opener = null;
function openAsk() {
  open('Ask about this story', h('div', {id: 'ask-body'}, ask(true)));
}
function open(title, ...content) {
  const asking = content[0]?.id === 'ask-body';
  sheet.replaceChildren(h('button', {class: 'btn', onclick: shut, 'aria-label': 'Close'}, asking ? icon('close') : 'Close'),
    h('h3', {id: 'sheet-title'}, asking ? icon('discussion') : '', title), ...content.flat(3).filter(Boolean));
  // A modal dialog would cover the card of a dictionary extension and block clicks on it, so the page behind is switched off here instead.
  if (!sheet.open) { opener = document.activeElement?.dataset.key; sheet.show(); scrim.hidden = false; bar.inert = main.inert = toast.inert = true; }
  sheet.scrollTop = 0;
}
function shut() {
  clearTimeout(press.timer);
  if (!sheet.open) return;
  scrim.hidden = true; bar.inert = main.inert = toast.inert = false;
  getSelection().removeAllRanges(); sheet.close(); sheet.replaceChildren();
  // An update may have redrawn the button that opened the panel.
  if (opener && !main.contains(document.activeElement) && !bar.contains(document.activeElement)) document.querySelector(`[data-key="${CSS.escape(opener)}"]`)?.focus({preventScroll: true});
}
sheet.addEventListener('close', () => load());
scrim.addEventListener('click', shut);
document.addEventListener('keydown', e => {
  if (e.key !== 'Escape' || !sheet.open || e.isComposing) return;
  // The first press belongs to a selected word and its dictionary card.
  if (!getSelection().isCollapsed) getSelection().removeAllRanges(); else shut();
});
const passage = p => h('div', null, h('p', {class: 's mute', style: {marginTop: '18px'}}, [p.publisher, date(p.date)].filter(Boolean).join(', ')),
  p.dated || p.passing ? h('p', {class: 's'}, p.dated ? h('span', {class: 'chip'}, 'Only for the date') : '', p.dated && p.passing ? ' ' : '', p.passing ? h('span', {class: 'chip'}, 'Mentioned in passing') : '') : '', h('p', {class: 'quote', style: {marginTop: '6px'}}, p.before ? p.before + ' ' : '', h('mark', null, p.quote), p.after ? ' ' + p.after : ''),
  h('p', {class: 's'}, outside(p.url, 'Open original', 'link'), h('span', {class: 'mute'}, ' ' + p.title)));
/** Says it once when no article is about the thing itself, and otherwise marks the quotes that come from an article about something else. */
function proof(passages) {
  const only = passages.length > 0 && passages.every(p => p.passing);
  return [only ? h('p', {class: 's', style: {marginTop: '12px'}}, passages.every(p => p.source === passages[0].source) ? 'The only article Parallax found on this is about something else and mentions it in passing.' : 'Parallax found no article about this itself. These are about something else and mention it in passing.') : '',
    passages.map(p => passage(only ? {...p, passing: false} : p))];
}
/** What happened, where to read about it, and what it has to do with what the reader saved. The quotes are there for whoever wants to check. */
function openEvent(e) {
  const saved = story.seed.site === 'Pasted text' ? 'the text you pasted' : story.seed.social ? 'the post you saved' : 'the article you saved';
  const sources = [...new Map((e.relation?.passages ?? []).map(p => [p.url, p])).values()];
  open(e.title, h('p', {class: 's mute'}, when(e) + (e.stated || !e.date ? '' : ', when it was reported')), story.provisional ? '' : h('p', {class: 'what'}, e.text),
    h('h4', null, 'Read about it'),
    e.read.length ? h('ul', {class: 'reads'}, e.read.map(r => h('li', null, outside(r.url, r.title, 'link'), h('small', {class: 'mute'}, [r.publisher, date(r.date), r.official ? 'official record' : '', r.found ? 'found by a search, not read by Parallax' : ''].filter(Boolean).join(', ')))))
      : h('p', {class: 's'}, e.looked ? 'Parallax searched and found no article about this itself. The articles it read only mention it.' : 'The articles Parallax read only mention this. It will look for one that is about it.'),
    e.relation ? h('div', {class: 'relate'}, h('h4', null, `How it relates to ${saved}`), h('p', null, e.relation.text), h('p', {class: 's'}, sources.map((p, i) => [i ? ', ' : 'From ', outside(p.url, p.publisher, 'link')])))
      : e.related ? h('div', {class: 'relate'}, h('h4', null, `How it relates to ${saved}`), h('p', null, 'Nothing Parallax has read shows a direct connection.'))
      : story.doing ? h('p', {class: 's mute', style: {marginTop: '18px'}}, `Parallax is still working out how this relates to ${saved}.`) : '',
    story.provisional ? '' : h('details', null, h('summary', {class: 's'}, plural(e.passages.length, 'quote') + ' behind this'), e.passages.map(passage)));
}
function openPoint(p) {
  open('Behind this answer', p.web ? h('span', {class: 'chip'}, 'From the web') : '', h('p', {class: 's', style: {marginTop: '12px'}}, `Parallax wrote “${p.text}” from the highlighted ${p.passages.length === 1 ? 'words' : 'quotes'}.`), proof(p.passages),
    p.discussion ? h('p', {class: 's', style: {marginTop: '14px'}}, 'Comments show what people are saying. They never count as sources.') : '');
}
const openPassages = (title, passages) => open(title, passages.map(passage));
function openSaying(s, position) {
  open(s.by, h('p', {class: 's mute'}, position.name), passage(s.passage),
    s.site ? h('p', {class: 's', style: {marginTop: '14px'}}, `One of ${plural(s.count, 'person', 'people')} whose comments Parallax grouped under “${position.name}”, from the comments it read. Comments show what people are saying. They never count as sources.`)
      : h('div', {class: 'actions s'}, h('p', null, `Parallax placed this quote under “${position.name}”. Wrong position? Move it to:`), story.positions.filter(p => p.id !== position.id).map(p =>
        h('button', {class: 'link', onclick: attempt(async () => { await api(`story/${story.id}/move`, {saying: s.id, position: p.id}); shut(); load(); })}, p.name))));
}
function openPaste(s) {
  open(s.title || s.publisher, pasteBox(`${story.id}/${s.id}`, 'Text of this page', `If you can read ${s.publisher} yourself, paste the text and Parallax will use it as one more source.`, async text => { await api(`story/${story.id}/text`, {source: s.id, text}); shut(); load(); }));
}
const openSettings = attempt(async () => {
  const {limits, used, googleSignIn} = await api('settings');
  const status = await api('status');
  const sessions = googleSignIn ? (await api('devices')).devices : [];
  const searches = h('input', {type: 'number', min: 0, max: 2000, value: limits.searches});
  open('Settings', account.email ? h('p', {class: 's mute'}, 'Signed in as ', account.email) : '', h('p', {class: 's', style: {marginTop: '10px'}}, 'Saving a story is the go-ahead for its searches and AI requests. When a limit is reached, stories wait and continue later. Parallax only uses free search routes.'),
    h('label', null, 'Searches in 24 hours', searches), h('small', {class: 'mute'}, `${used.searches} used`),
    h('p', {class: 's mute', style: {marginTop: '16px'}}, `AI requests in 24 hours: ${used.aiRequests}. Server account limits apply.`),
    h('p', {class: 's mute', style: {marginTop: '16px'}}, `Reddit and X: ${used.social} of 180 calls used in 24 hours.`),
    h('div', {style: {marginTop: '20px'}}, h('button', {class: 'btn', onclick: attempt(async () => { await api('settings', {searches: searches.value}); shut(); say('Settings saved.'); })}, 'Save search limit')),
    h('div', {class: 's', style: {marginTop: '18px'}},
      h('b', null, 'Server'),
      h('p', null, [status.codex === 'signed_out' ? 'Codex is signed out.' : '',
        status.monid === 'refused' ? 'Monid refused the key.' : status.monid === 'missing' ? 'Monid needs a key.' : '',
        status.overdue ? plural(status.overdue, 'overdue job', 'overdue jobs') : ''].filter(Boolean).join(' ') || 'No reported problems.')),
    sessions.length ? h('div', {class: 's', style: {marginTop: '16px'}}, h('b', null, 'Signed-in sessions'),
      sessions.map(device => h('div', {class: 'actions'}, new Date(device.created).toLocaleString(),
        device.current ? ' · This session' : h('button', {class: 'link', onclick: attempt(async () => {
          await api('devices/' + device.id + '/remove', {}); shut(); await openSettings();
        })}, 'Sign out')))) : '',
    googleSignIn ? h('div', {class: 'actions'}, h('button', {class: 'link', onclick: attempt(async () => {
      await api('auth/logout', {});
      changes?.postMessage('check');
      leave();
    })}, 'Sign out of Parallax')) : '');
});

// Start

document.addEventListener('paste', e => {
  if (/^(INPUT|TEXTAREA)$/.test(e.target.tagName) || sheet.open || route()) return;
  const text = e.clipboardData.getData('text');
  if (text.trim()) { e.preventDefault(); save(text); }
});
addEventListener('hashchange', () => { shut(); load(); });
// A browser allows six connections to one address, so tabs in the background give theirs up and catch up when they return.
function listen() {
  stream?.close(); stream = null;
  if (document.hidden) return;
  stream = new EventSource(prefix + 'events' + (account.session ? '?session=' + encodeURIComponent(account.session) : ''));
  stream.onerror = () => { if (account.session) api('me').catch(() => {}); else if (stream?.readyState === EventSource.CLOSED) soon(); };
  stream.onmessage = e => { if (!route() || !e.data || e.data === route()) soon(); };
}
document.addEventListener('visibilitychange', () => { listen(); if (account.session && !document.hidden) api('me').catch(() => {}); if (!document.hidden && (!sheet.open || $('ask-body'))) load(); });
listen();
setInterval(() => { if (!document.hidden && (!sheet.open || $('ask-body'))) load(); }, 60000);
load();
