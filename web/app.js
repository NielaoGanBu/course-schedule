// 上理课表前端：无构建、无依赖。数据来自 POST /api/schedule，保存在本机 localStorage。
import { examStatus } from './study.mjs';
import { createScheduleUpdates } from './schedule-update.mjs';
import { setupTools } from './tools.mjs';

const STORE_KEY = 'usst-kb:v1';
const DAY_NAMES = ['', '周一', '周二', '周三', '周四', '周五', '周六', '周日'];
const DAY_MS = 864e5;
// 学校接口拿不到节次时间时的兜底（2026-11 从教务 xskbcx_cxRjc 读到的本部作息）
const FALLBACK_PERIODS = [
  ['08:00', '08:40'], ['08:45', '09:25'], ['09:45', '10:25'], ['10:30', '11:10'], ['11:15', '11:55'],
  ['13:00', '13:40'], ['13:45', '14:25'], ['14:45', '15:25'], ['15:30', '16:10'], ['16:15', '16:55'],
  ['18:00', '18:40'], ['18:45', '19:25'], ['19:30', '20:10'],
].map(([start, end], i) => ({ n: i + 1, start, end }));

const $ = (id) => document.getElementById(id);
const el = (tag, cls, text) => {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
};

const params = new URLSearchParams(location.search);
const state = { data: null, username: '', savedAt: null, view: 'today', week: null, demo: params.has('demo'), holidays: {} };

// ---------- 深色模式 ----------
const THEME_KEY = 'usst-kb:theme';
const darkMedia = matchMedia('(prefers-color-scheme: dark)');
function savedTheme() {
  try {
    const v = localStorage.getItem(THEME_KEY);
    return v === 'dark' || v === 'light' ? v : '';
  } catch { return ''; }
}
function isDarkTheme(pref = savedTheme()) {
  return pref ? pref === 'dark' : darkMedia.matches;
}
function applyTheme(pref = savedTheme()) {
  if (pref === 'dark' || pref === 'light') document.documentElement.dataset.theme = pref;
  else delete document.documentElement.dataset.theme;
  if ($('appearance')) $('appearance').value = pref;
  const dark = isDarkTheme(pref);
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) meta.setAttribute('content', dark ? '#0b0f17' : '#f7f8fa');
  const appleBar = document.querySelector('meta[name="apple-mobile-web-app-status-bar-style"]');
  if (appleBar) appleBar.setAttribute('content', dark ? 'black-translucent' : 'default');
  const btn = $('theme-toggle');
  if (btn) {
    const label = dark ? '切换到浅色模式' : '切换到深色模式';
    btn.setAttribute('aria-label', label);
    btn.title = label;
  }
}
function initTheme() {
  applyTheme();
  const btn = $('theme-toggle');
  if (btn) {
    btn.onclick = () => {
      const next = isDarkTheme() ? 'light' : 'dark';
      try { localStorage.setItem(THEME_KEY, next); } catch {}
      applyTheme(next);
    };
  }
  darkMedia.addEventListener?.('change', () => { if (!savedTheme()) applyTheme(''); });
}
initTheme();

// ---------- 时间 ----------
function now() {
  const o = params.get('now'); // 调试：?now=2026-11-23T10:05
  const d = o ? new Date(o) : new Date();
  return isNaN(d) ? new Date() : d;
}
const toMin = (hhmm) => { const [h, m] = hhmm.split(':').map(Number); return h * 60 + m; };
const minOfDay = (d) => d.getHours() * 60 + d.getMinutes();
const isoDay = (d) => (d.getDay() + 6) % 7 + 1; // 1 = 周一
const isoDate = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
const localDate = (s) => { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); };
const startOfDay = (d) => new Date(d.getFullYear(), d.getMonth(), d.getDate());
const md = (d) => `${d.getMonth() + 1}月${d.getDate()}日`;
const hm = (d) => `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;

function fmtDur(mins) {
  if (mins < 60) return `${mins} 分钟`;
  const h = Math.floor(mins / 60), m = mins % 60;
  return m ? `${h} 小时 ${m} 分钟` : `${h} 小时`;
}

// ---------- 数据派生 ----------
const periods = () => (state.data.periods && state.data.periods.length ? state.data.periods : FALLBACK_PERIODS);
const period = (n) => periods().find((p) => p.n === n) || FALLBACK_PERIODS[n - 1];
const timeOf = (c) => ({ start: period(c.startSection)?.start || '--:--', end: period(c.endSection)?.end || '--:--' });

function termMonday() {
  const cal = state.data.calendar;
  if (!cal) return null;
  const s = localDate(cal.start);
  return new Date(s.getFullYear(), s.getMonth(), s.getDate() - (isoDay(s) - 1));
}
function weekOf(date) {
  const mon = termMonday();
  if (!mon) return null;
  return Math.floor((startOfDay(date) - mon) / DAY_MS / 7) + 1;
}
function dateOf(week, day) {
  const mon = termMonday();
  return mon ? new Date(mon.getFullYear(), mon.getMonth(), mon.getDate() + (week - 1) * 7 + day - 1) : null;
}
const maxWeek = () => Math.max(1, ...state.data.courses.flatMap((c) => c.weeks));
const coursesOn = (week, day) =>
  state.data.courses.filter((c) => c.day === day && c.weeks.includes(week)).sort((a, b) => a.startSection - b.startSection);
const holidayOf = (d) => (d && state.holidays ? state.holidays[isoDate(d)] || null : null);

/** 某一天的实际课表：放假日为空，调休补课按被替代那天排课 */
function slotsOnDate(d) {
  const w = weekOf(d);
  const info = holidayOf(d);
  if (info?.off) return { courses: [], week: w, info, makeupSource: null };
  if (info?.as) {
    const src = localDate(info.as);
    const srcW = weekOf(src);
    const list = srcW != null && srcW >= 1 && srcW <= maxWeek() ? coursesOn(srcW, isoDay(src)) : [];
    return { courses: list, week: srcW, info, makeupSource: src };
  }
  const list = w != null && w >= 1 && w <= maxWeek() ? coursesOn(w, isoDay(d)) : [];
  return { courses: list, week: w, info, makeupSource: null };
}

function statusAt(c, date) {
  const t = timeOf(c), m = minOfDay(date);
  if (t.start === '--:--' || t.end === '--:--') return 'unknown';
  if (m >= toMin(t.end)) return 'done';
  if (m >= toMin(t.start)) return 'live';
  return 'upcoming';
}

/** 从现在往后找下一节课（最多看到学期结束，自动跳过放假日并处理调休补课） */
function findNext(from) {
  const w0 = weekOf(from);
  if (w0 == null) return null;
  for (let i = 0; i < 7 * 30; i++) {
    const d = new Date(from.getFullYear(), from.getMonth(), from.getDate() + i);
    const w = weekOf(d);
    if (w > maxWeek()) return null;
    if (w < 1) continue;
    const slot = slotsOnDate(d);
    for (const c of slot.courses) {
      if (statusAt(c, from) === 'unknown') continue;
      if (i > 0 || statusAt(c, from) === 'upcoming') {
        return { course: c, date: d, offset: i, week: slot.week, info: slot.info };
      }
    }
  }
  return null;
}

// ---------- 存储 ----------
let storedSchedule = null;
function load() {
  try {
    storedSchedule = localStorage.getItem(STORE_KEY);
    const v = JSON.parse(storedSchedule || 'null');
    if (v && v.data && Array.isArray(v.data.courses)) Object.assign(state, { data: v.data, username: v.username || '', savedAt: v.savedAt, changes: v.changes });
  } catch { /* 隐私模式等情况下读不到，就当没登录 */ }
}
function save(snapshot) {
  // 其他标签页可能已更新、切换账号或退出，不用旧预览覆盖它的课表。
  let current;
  try { current = localStorage.getItem(STORE_KEY); } catch { /* 隐私模式 */ }
  if (current !== undefined && current !== storedSchedule) {
    throw new Error('本机课表已在其他页面更改，请刷新页面后再试。');
  }
  try {
    const raw = JSON.stringify(snapshot);
    localStorage.setItem(STORE_KEY, raw);
    storedSchedule = raw;
  } catch {
    if (storedSchedule) throw new Error('无法保存课表，请检查浏览器存储空间后重试。');
    // 没有已存课表时，仍允许隐私模式用户在本页查看。
  }
}
const updates = createScheduleUpdates(state, save);

addEventListener('storage', event => {
  if (!storedSchedule || event.storageArea !== localStorage || (event.key !== null && event.key !== STORE_KEY)) return;
  // 其他标签页退出或切换账号、学期后，不能继续展示旧账号的预览或使用旧撤销记录。
  let other;
  try { other = JSON.parse(event.newValue); } catch { return; }
  const term = state.data?.term;
  if (other?.username === state.username && other?.data?.term?.xnm === term?.xnm
      && other?.data?.term?.xqm === term?.xqm) return;
  cancelLogin();
  updates.clear();
  location.reload();
});

// ---------- 不得翘课 ----------
// 和课表分开存：更新课表不会把标记冲掉。all 按课名标整门课；one 只标某一周的某一节。
const MUST_KEY = 'usst-kb:must:v1';
const must = { all: {}, one: {} };
const oneKey = (c, week) => `${c.name}|${week}|${c.day}|${c.startSection}`;
function loadMust() {
  try {
    const v = JSON.parse(localStorage.getItem(MUST_KEY) || 'null');
    if (v) { must.all = v.all || {}; must.one = v.one || {}; }
  } catch {}
}
function saveMust() {
  try { localStorage.setItem(MUST_KEY, JSON.stringify(must)); } catch {}
  syncNative();
}
/** 这一节是不是不得翘课；单节的标记优先于整门课的（单节可以写更具体的理由） */
function mustOf(c, week) {
  const k = week != null ? oneKey(c, week) : null;
  if (k && Object.hasOwn(must.one, k)) return { scope: 'one', reason: must.one[k] };
  if (Object.hasOwn(must.all, c.name)) return { scope: 'all', reason: must.all[c.name] };
  return null;
}
const mustLine = (m) => (m.reason ? `不得翘课 · ${m.reason}` : '不得翘课');

// ---------- 安卓 App ----------
// 在安卓 App（android/，WebView 套这个网页）里，App 只给本站注入 KbApp。
// 课表和“不得翘课”标记交给 App 存一份，桌面小组件用它显示下一节课；浏览器里没有 KbApp，什么都不做。
const nativeApp = window.KbApp && typeof window.KbApp.postMessage === 'function' ? window.KbApp : null;
function syncNative() {
  if (!nativeApp) return;
  try {
    nativeApp.postMessage(JSON.stringify(state.data ? { type: 'schedule', data: state.data, must } : { type: 'clear' }));
  } catch { /* App 收不到也不影响网页 */ }
}

// 线上的 CSP 只允许样式表里的样式，标签上写的 style="…" 会被浏览器丢掉；
// 首页示意课表的位置写在 data-style 里，由脚本设置（脚本设置的样式不受这条限制）
for (const n of document.querySelectorAll('[data-style]')) n.style.cssText = n.dataset.style;

// ---------- 视图切换 ----------
// 首页、登录页和课表各有一个 h1，同一时间只把其中一个留在文档里
const sections = { landing: $('landing'), login: $('login'), app: $('app') };
function mount(name) {
  const main = $('main');
  for (const [k, node] of Object.entries(sections)) {
    if (k === name) { if (!node.isConnected) main.append(node); node.hidden = false; }
    else node.remove();
  }
}

function hideBar() {
  document.querySelector('.tabs').hidden = true;
  document.querySelector('.bar-end').hidden = true;
}

function showLanding() {
  mount('landing');
  hideBar();
  initLandingShowcase();
  scrollTo({ top: 0 });
  document.title = '上理课表';
  maybeShowInstall();
}

/** canCancel：已有课表时从“更新课表”进来，返回到课表；否则返回首页 */
function showLogin({ canCancel = false } = {}) {
  for (const field of document.querySelectorAll('.study input[type=password]')) field.value = '';
  cancelLogin();
  mount('login');
  hideBar();
  hideInstall();
  updateLandingMotion();
  const updating = canCancel && state.data;
  $('login-title').textContent = updating ? '更新课表' : '登录';
  $('login-sub').textContent = updating
    ? `${state.savedAt ? `现在的课表更新于 ${md(new Date(state.savedAt))} ${hm(new Date(state.savedAt))}。` : ''}更新失败不会影响已保存的课表。`
    : '上海理工大学统一身份认证';
  $('submit').disabled = $('username').disabled = $('password').disabled = false;
  $('submit').textContent = updating ? '登录并预览' : '登录并读取课表';
  $('cancel').textContent = updating ? '返回课表' : '返回首页';
  // 从首页或“更新课表”进来时都记了一条历史，“返回”就是退一步；直接打开 #login 时没有上一步
  $('cancel').onclick = () => {
    cancelLogin();
    if (history.state?.login) history.back();
    else if (updating) backToApp();
    else showLanding();
  };
  $('form-error').hidden = true;
  for (const f of [$('username'), $('password')]) f.setAttribute('aria-invalid', 'false');
  $('username').value = state.username || '';
  $('password').value = '';
  (state.username ? $('password') : $('username')).focus({ preventScroll: true });
  scrollTo({ top: 0 });
  document.title = updating ? '更新课表 · 上理课表' : '登录 · 上理课表';
}

const resetTools = setupTools({ $: id => sections.app.querySelector('#' + id), el, btn, state, now, weekOf, isoDay, dateOf, md, days: DAY_NAMES, periods });
let toolsData;
function showApp() {
  mount('app');
  if (toolsData !== state.data) {
    toolsData = state.data;
    resetTools();
  }
  updateLandingMotion();
  document.querySelector('.tabs').hidden = false;
  document.querySelector('.bar-end').hidden = false;
  const t = now();
  if (state.week == null) state.week = defaultWeek(t);
  render();
  document.title = '上理课表';
  maybeShowInstall();
  syncNative();
}

const clampWeek = (w) => Math.min(Math.max(w, 1), maxWeek());
const hasWeekend = () => state.data.courses.some((c) => c.day >= 6);
/** 周六周日打开时，没有周末课（且今天不是调休补课）就直接看下周 */
function defaultWeek(t) {
  const w = weekOf(t) ?? 1;
  return clampWeek(isoDay(t) >= 6 && !hasWeekend() && !holidayOf(t)?.as ? w + 1 : w);
}

function changeRows(diff) {
  return (diff || []).map(change => {
    const li = el('li'), text = el('div', '', change.label);
    text.append(el('small', '', change.weeks[0] ? '第 ' + change.weeks.join('、') + ' 周' : '周次未定'));
    li.append(el('b', '', change.action), text);
    return li;
  });
}

function setView(v) {
  if (v === 'schedule') v = 'today';
  state.view = v;
  $('tools').hidden = v !== 'tools';
  $('me').hidden = v !== 'me';
  if (v !== 'tools') for (const field of document.querySelectorAll('.study input[type=password]')) field.value = '';
  if (v === 'me') {
    $('appearance').value = savedTheme();
    $('account').textContent = state.username ? '学号 ' + state.username : '演示课表';
    const { xnm, xqm } = state.data.term || {};
    $('account-stamp').textContent = [xnm && xnm + ' 学年', xqm && '第 ' + ({3:1,12:2,16:3}[xqm] || xqm) + ' 学期', $('stamp').textContent].filter(Boolean).join(' · ');
    const diff = state.changes;
    $('change-summary').textContent = !diff ? '再次更新同一学期的课表后，可在这里查看变化。'
      : diff.length ? '与上次相比，以下排课有变化。' : '与上次相比，排课没有变化。';
    $('changes').replaceChildren(...changeRows(diff));
    undoButton.hidden = !updates.canUndo();
  }
  $('app').dataset.view = v;
  for (const b of document.querySelectorAll('.tabs button')) b.setAttribute('aria-selected', String(b.dataset.view === v || (b.dataset.view === 'schedule' && ['week','today'].includes(v))));
  if (v === 'week' || v === 'today') placeNowLine();
  updateFloat();
}

/** 手机“今天”页：大卡片上的地点滚到顶栏下面以后，浮出一张小卡片 */
const phone = matchMedia('(max-width: 760px)');
function updateFloat() {
  const f = $('now-float');
  if (!f?.isConnected) return;
  const room = $('now').querySelector('.now-room');
  const on = !!room && phone.matches && state.view === 'today' && room.getBoundingClientRect().bottom < 56;
  if (on === f.classList.contains('is-shown')) return;
  f.classList.toggle('is-shown', on);
  f.inert = !on;
}

// ---------- 渲染：今天 ----------
function renderToday() {
  const t = now();
  const w = weekOf(t);
  const d = isoDay(t);
  $('today-title').textContent = `${md(t)} ${DAY_NAMES[d]}`;

  const todaySlot = slotsOnDate(t);
  const list = todaySlot.courses;
  const todayWeek = todaySlot.week;
  let sub;
  if (w == null) sub = '没读到开学日期，周次按第 1 周显示';
  else if (todaySlot.info?.off) sub = `第 ${w} 周 · ${todaySlot.info.name || '放假'}，今天停课`;
  else if (todaySlot.info?.as) {
    const srcName = DAY_NAMES[isoDay(todaySlot.makeupSource)];
    sub = `第 ${w} 周 · ${todaySlot.info.name || '调休补课'}（按${srcName}上课）${list.length ? ` · ${list.length} 门课` : ' · 无课'}`;
  } else if (w < 1) sub = `还有 ${Math.ceil((termMonday() - startOfDay(t)) / DAY_MS)} 天开学`;
  else if (w > maxWeek()) sub = `第 ${w} 周 · 这学期的课已经结束`;
  else if (!list.length) sub = `第 ${w} 周 · 今天没有课`;
  else sub = `第 ${w} 周 · 今天 ${list.length} 门课，${timeOf(list[list.length - 1]).end} 下课`;
  $('today-sub').textContent = sub;

  // 现在 / 下一节：有课时整张卡片是打开详情的按钮，节次尺放在卡片底部
  const live = list.find((c) => statusAt(c, t) === 'live');
  const next = live ? null : findNext(t);
  const focus = live || next?.course;
  const focusWeek = live ? todayWeek : next ? next.week : null;
  const box = el(focus ? 'button' : 'div', 'now');
  const wrap = $('now');
  const mini = $('now-mini');
  wrap.className = 'flow';
  if (!focus) {
    box.append(el('span', 'now-empty', w != null && w > maxWeek() ? '这学期没有更多课了。' : '后面没有排课。'));
    mini.replaceChildren();
  } else {
    const tm = timeOf(focus);
    const mk = mustOf(focus, focusWeek);
    let label, cls = 'now-state', count = null;
    if (live) {
      const left = toMin(tm.end) - minOfDay(t);
      label = `正在上课 · 还有 ${fmtDur(left)}下课`;
      count = left < 60 ? countNode(left, '下课') : null;
    } else if (next.offset === 0) {
      const left = toMin(tm.start) - minOfDay(t);
      label = `下一节 · ${fmtDur(left)}后上课`;
      count = left < 60 ? countNode(left, '上课') : null;
    } else {
      cls += ' quiet';
      const when = next.offset === 1 ? '明天' : next.offset === 2 ? '后天' : `${md(next.date)}`;
      const prefix = todaySlot.info?.off ? `${todaySlot.info.name || '放假'}停课` : list.length ? '今天的课上完了' : '今天没有课';
      label = `${prefix} · 下一节在${when}（${DAY_NAMES[isoDay(next.date)]}）`;
    }
    box.type = 'button';
    box.setAttribute('aria-label', `${label}，${focus.name}，${focus.room || '未排地点'}${mk ? '，' + mustLine(mk) : ''}，打开课程详情`);
    // 有倒计时数字时，状态行只留“正在上课 / 下一节”，剩余时间交给右上角的大数字
    box.append(
      el('span', cls, count ? (live ? '正在上课' : '下一节') : label),
      // 没排教室时，大字让给课名，“未排地点”退到下面的灰色小字里，免得最大的字是一句“缺失”
      ...(hasRoom(focus.room)
        ? [el('span', 'now-name', focus.name), el('span', 'now-room', focus.room)]
        : [el('span', 'now-room is-name', focus.name)]),
      el('span', 'now-meta', `${hasRoom(focus.room) ? '' : `${focus.room || '未排地点'} · `}${tm.start}–${tm.end} · 第 ${focus.startSection}–${focus.endSection} 节${focus.teacher ? ' · ' + shortTeachers(focus.teacher) : ''}`),
    );
    if (mk) {
      const line = el('span', 'now-must');
      line.append(el('b', null, '不得翘课'), el('span', null, mk.reason || '已标记'));
      box.append(line);
    }
    if (count) box.append(count);
    box.onclick = () => openDetail(focus, focusWeek);
    wrap.classList.add('is-on', live ? 'is-live' : cls.includes('quiet') ? 'is-quiet' : 'is-next');
    wrap.classList.toggle('is-must', !!mk);

    // 手机上大卡片滚出屏幕后，顶上浮出的小卡片
    $('now-float').classList.toggle('is-must', !!mk);
    $('now-float').classList.toggle('is-live', !!live);
    const row = el('span', 'mini-row');
    row.append(el('span', 'mini-name', focus.name));
    if (hasRoom(focus.room)) row.append(el('span', 'mini-room', focus.room));
    mini.replaceChildren(el('span', `mini-state${cls.includes('quiet') ? ' quiet' : ''}`, label), row);
    if (mk) mini.append(el('span', 'mini-must', mustLine(mk)));
    mini.setAttribute('aria-label', box.getAttribute('aria-label'));
    mini.onclick = () => openDetail(focus, focusWeek);
  }
  box.append(renderRuler(list, t));
  wrap.replaceChildren(box);

  const ol = $('day-list');
  ol.replaceChildren();
  if (!list.length) {
    const emptyText = todaySlot.info?.off ? `${todaySlot.info.name || '放假'}，今天停课。` : '今天没有课。';
    ol.append(el('li', 'day-empty', emptyText));
  }
  for (const c of list) ol.append(dayRow(c, statusAt(c, t), todayWeek));

  // 下一个上课日（自动跳过放假日，识别调休补课）
  const later = $('later-list');
  later.replaceChildren();
  for (let i = 1; i <= 21; i++) {
    const d2 = new Date(t.getFullYear(), t.getMonth(), t.getDate() + i);
    const w2 = weekOf(d2);
    if (w2 == null || w2 > maxWeek()) break;
    if (w2 < 1) continue;
    const s2 = slotsOnDate(d2);
    if (!s2.courses.length) continue;
    const when = i === 1 ? '明天' : i === 2 ? '后天' : md(d2);
    const tag = s2.info?.as ? ' · 调休补课' : '';
    $('later-title').textContent = `${when} · ${DAY_NAMES[isoDay(d2)]}${tag} · ${s2.courses.length} 门课`;
    for (const c of s2.courses) later.append(dayRow(c, 'upcoming', s2.week));
    break;
  }
  $('later-block').hidden = !later.children.length;
  $('day-title').textContent = todaySlot.info?.off
    ? `今天 · ${todaySlot.info.name || '放假'}停课`
    : list.length ? `今天 · ${list.length} 门课` : '今天';
  renderExams(t);
  updateFloat();
}

/** “现在”卡右上角的倒计时，只在一小时以内出现；再远的时间写在状态行里（“1:30”容易被读成钟点） */
function countNode(mins, what) {
  const s = el('span', 'now-count');
  s.setAttribute('aria-hidden', 'true'); // 读屏用卡片的 aria-label，里面有完整的“还有 … 下课”
  s.append(el('b', null, String(mins)), el('small', null, `分钟后${what}`));
  return s;
}

/** 课程列表的一行：状态点 · 课名（不得翘课） · 时间 · 教室；老师和节次在详情里 */
function dayRow(c, st, week) {
  const tm = timeOf(c);
  const li = el('li');
  const b = el('button', `day-row ${st}`);
  b.type = 'button';
  const main = el('span', 'day-main');
  main.append(el('span', 'day-name', c.name));
  const mk = mustOf(c, week);
  if (mk) main.append(el('span', 'day-must', mustLine(mk)));
  b.append(
    el('span', 'day-dot'),
    main,
    el('span', 'day-time', `${tm.start}–${tm.end}`),
    el('span', 'day-room', c.room || '未排地点'),
  );
  b.onclick = () => openDetail(c, week);
  li.append(b);
  return li;
}

/** 节次尺：上面一条按真实时长画出的课程段，下面是每半小时一根的刻度，整点长一些 */
function renderRuler(list, t) {
  const ps = periods();
  const t0 = toMin(ps[0].start), t1 = toMin(ps[ps.length - 1].end);
  const pct = (m) => ((m - t0) / (t1 - t0)) * 100;
  const m = minOfDay(t);
  const track = el('span', 'ruler-track');
  for (const p of ps) {
    const c = list.find((x) => p.n >= x.startSection && p.n <= x.endSection);
    const seg = el('span', 'ruler-seg');
    if (c) {
      seg.classList.add('has');
      const st = statusAt(c, t);
      if (st === 'done' || toMin(p.end) <= m) seg.classList.add('done');
      else if (st === 'live') seg.classList.add('live');
    }
    seg.style.left = pct(toMin(p.start)) + '%';
    seg.style.width = pct(toMin(p.end)) - pct(toMin(p.start)) + '%';
    track.append(seg);
  }
  const ticks = el('span', 'ruler-ticks');
  for (let k = Math.ceil(t0 / 30) * 30; k <= t1; k += 30) {
    const tick = el('span', k % 60 ? 'tick' : 'tick major');
    tick.style.left = pct(k) + '%';
    ticks.append(tick);
  }
  const labels = el('span', 'ruler-labels');
  // 每四小时标一个整点：08:00、12:00、16:00、20:00
  for (let k = Math.ceil(t0 / 240) * 240; k <= t1; k += 240) {
    const sp = el('span', null, `${String(k / 60).padStart(2, '0')}:00`);
    sp.style.left = pct(k) + '%';
    labels.append(sp);
  }
  const ruler = el('span', 'ruler');
  ruler.setAttribute('aria-hidden', 'true');
  ruler.append(track, ticks, labels);
  if (m >= t0 && m <= t1) {
    const nowMark = el('span', 'ruler-now');
    nowMark.style.left = pct(m) + '%';
    ruler.append(nowMark);
  }
  return ruler;
}

// 周课表窄格子里用同学平时的叫法；详情和“今天”列表仍是全名
const NICKNAMES = [
  [/^毛泽东思想和中国特色社会主义理论体系概论/, '毛概'],
  [/^习近平新时代中国特色社会主义思想概论/, '习概'],
  [/^马克思主义基本原理/, '马原'],
  [/^思想道德与法治/, '思修'],
  [/^中国近现代史纲要/, '近代史纲要'],
];
/** “3-18周” → “3–18 周”，和全站“第 3–5 节”的写法一致 */
const fmtWeeks = (s) => (s || '').replace(/(\d)-(\d)/g, '$1–$2').replace(/(\d)周/g, '$1 周').replace(/,/g, '，');

/** 课名：括号后缀整体不拆；结尾的字母数字和前一个字绑在一起，避免末行只剩“B” */
function nameNode(cls, text) {
  const span = el('span', cls);
  const m = text.match(/^(.*?)(.)([A-Za-z0-9]*)([（(][^）)]*[）)])?$/);
  if (!m || (!m[3] && !m[4])) { span.textContent = text; return span; }
  const [, head, last, alnum, paren = ''] = m;
  // “A(2)”“(3)”这类三个字符以上的后缀自成一段，可以在它前面换行（“大学物理 / A(2)”）；
  // 只有一个字母时（“统计B”）仍和前一个字绑在一起
  if ((alnum + paren).length >= 3 && paren.length <= 3) {
    span.append(head + last, el('span', 'nb', alnum + paren));
    return span;
  }
  if (paren.length > 3) {
    // 长括号“（双语）”整体一段，前面的“论A”另成一段
    span.append(head, el('span', 'nb', last + alnum), el('span', 'nb', paren));
  } else {
    span.append(head, el('span', 'nb', last + alnum + paren));
  }
  return span;
}
/** 教室：优先在楼名后断行（“综合楼 / B区204”），其次在门牌号前；门牌号那段不拆 */
function roomNode(text) {
  const span = el('span', 'block-room');
  const t = text || '未排地点';
  const m = t.match(/^(.+?[楼馆])([A-Za-z]?区?\d+\S*)$/) || t.match(/^(.+?)(\d+\S*)$/);
  if (!m) { span.textContent = t; return span; }
  span.append(m[1], document.createElement('wbr'), el('span', 'nb', m[2]));
  return span;
}

const nickname = (name) => NICKNAMES.find(([re]) => re.test(name))?.[1] || null;

/** 教务对没排教室的课直接给“未排地点”这几个字，当成没有教室 */
const hasRoom = (r) => !!r && !/^未排/.test(r);

const shortTeachers = (s) => {
  const list = (s || '').split(/[,，、]/).filter(Boolean);
  return list.length > 2 ? `${list[0]}等 ${list.length} 位老师` : list.join('、');
};

// ---------- 渲染：周 ----------
function renderWeek() {
  const t = now();
  const w = state.week;
  const curW = weekOf(t);
  const hasWeekMakeup = [6, 7].some((day) => holidayOf(dateOf(w, day))?.as);
  const showWeekend = hasWeekend() || hasWeekMakeup;
  const days = showWeekend ? 7 : 5;

  $('week-title').textContent = `第 ${w} 周${w === curW ? '（本周）' : w === curW + 1 ? '（下周）' : ''}`;
  const d1 = dateOf(w, 1), dN = dateOf(w, days);
  let activeCount = 0;
  for (let d = 1; d <= days; d++) {
    const dt = dateOf(w, d);
    activeCount += dt ? slotsOnDate(dt).courses.length : coursesOn(w, d).length;
  }
  $('week-range').textContent = `${d1 ? `${md(d1)} – ${md(dN)} · ` : ''}${activeCount} 次课`;
  $('prev').disabled = w <= 1;
  $('next').disabled = w >= maxWeek();
  // 用 visibility 而不是 hidden：按钮占位不变，‹ › 不会跟着移动
  $('this-week').classList.toggle('is-away', !(curW == null || w === defaultWeek(t)));

  const ps = periods();
  // 行：表头 + 每节一行；相邻两节间隔 30 分钟以上（午饭、晚饭）插一条间隔行
  const rows = ['auto'];
  const rowOf = {};
  const gaps = [];
  ps.forEach((p, i) => {
    if (i > 0 && toMin(p.start) - toMin(ps[i - 1].end) >= 30) {
      rows.push('16px');
      gaps.push({ row: rows.length, label: toMin(p.start) < 15 * 60 ? '午休' : '晚饭' });
    }
    rows.push('var(--row)');
    rowOf[p.n] = rows.length;
  });

  const g = $('grid');
  g.dataset.date = isoDate(t);
  g.replaceChildren();
  g.style.setProperty('--days', days);
  g.style.gridTemplateRows = rows.join(' ');
  const todayCol = w === curW && isoDay(t) <= days ? isoDay(t) : null;

  const corner = el('div', 'g-corner');
  corner.style.gridArea = '1 / 1';
  g.append(corner);
  const weekCalNotes = [];
  for (let d = 1; d <= days; d++) {
    const h = el('div', `g-head${d === todayCol ? ' is-today' : ''}`);
    h.style.gridArea = `1 / ${d + 1}`;
    h.dataset.day = d;
    const date = dateOf(w, d);
    const info = holidayOf(date);
    h.append(el('b', null, date ? String(date.getDate()) : DAY_NAMES[d].slice(1)), document.createTextNode(DAY_NAMES[d]));
    if (info?.off) {
      h.append(el('i', 'g-tag is-off', '休'));
      h.title = `${info.name || '放假'}停课`;
      weekCalNotes.push(`${md(date)}${info.name ? `（${info.name}停课）` : '停课'}`);
    } else if (info?.as) {
      const src = localDate(info.as);
      h.append(el('i', 'g-tag is-makeup', '补'));
      h.title = `${info.name || '调休补课'}（按${DAY_NAMES[isoDay(src)]}上课）`;
      weekCalNotes.push(`${md(date)}按${DAY_NAMES[isoDay(src)]}补课`);
    }
    g.append(h);
  }
  for (const p of ps) {
    const lab = el('div', 'g-label');
    lab.style.gridArea = `${rowOf[p.n]} / 1`;
    lab.dataset.n = p.n;
    lab.append(el('b', null, String(p.n)), el('span', null, p.start));
    g.append(lab);
    for (let d = 1; d <= days; d++) {
      const cell = el('div', `g-cell${d === todayCol ? ' is-today' : ''}`);
      cell.style.gridArea = `${rowOf[p.n]} / ${d + 1}`;
      g.append(cell);
    }
  }
  for (const gp of gaps) {
    const gap = el('div', 'g-gap');
    gap.style.gridArea = `${gp.row} / 1 / ${gp.row + 1} / ${days + 2}`;
    gap.append(el('span', null, gp.label));
    g.append(gap);
  }

  for (let d = 1; d <= days; d++) {
    const date = dateOf(w, d);
    const info = holidayOf(date);
    const isOff = !!info?.off;
    const slot = date && info?.as ? slotsOnDate(date) : null;
    const list = slot ? slot.courses : coursesOn(w, d);
    const effWeek = slot ? slot.week : w;
    // 同一时段有两门课（冲突）时并排显示
    // 列号只是本次渲染的布局数据，不写回课表或撤销快照。
    const lanes = [], laneOf = new Map();
    for (const c of list) {
      let lane = lanes.findIndex((end) => end < c.startSection);
      if (lane < 0) { lane = lanes.length; lanes.push(0); }
      lanes[lane] = c.endSection;
      laneOf.set(c, lane);
    }
    for (const c of list) {
      const overlap = list.filter((o) => o.startSection <= c.endSection && o.endSection >= c.startSection);
      const n = Math.max(...overlap.map((o) => laneOf.get(o))) + 1;
      const b = el('button', `block${isOff ? ' is-off' : ''}`);
      b.type = 'button';
      b.style.gridArea = `${rowOf[c.startSection]} / ${d + 1} / ${rowOf[c.endSection] + 1} / ${d + 2}`;
      if (n > 1) {
        b.style.width = `calc(${100 / n}% - 4px)`;
        b.style.marginLeft = `calc(${(100 * laneOf.get(c)) / n}% + 2px)`;
        b.style.justifySelf = 'start';
      }
      if (!isOff) {
        if (d === todayCol) {
          const st = statusAt(c, t);
          if (st !== 'upcoming') b.classList.add(st);
        } else if (curW != null && (w < curW || (w === curW && d < isoDay(t)))) {
          b.classList.add('done');
        }
      }
      const nick = nickname(c.name);
      b.append(nameNode(`block-name${nick ? ' has-nick' : ''}`, c.name));
      if (nick) b.append(el('span', 'block-nick', nick));
      b.append(roomNode(isOff ? `${info.name || '放假'}停课` : c.room));
      const mk = !isOff ? mustOf(c, effWeek) : null;
      if (mk) b.classList.add('must');
      b.setAttribute(
        'aria-label',
        `${DAY_NAMES[d]} 第 ${c.startSection}–${c.endSection} 节 ${c.name} ${c.room}${isOff ? `，${info.name || '放假'}停课` : ''}${mk ? '，' + mustLine(mk) : ''}`,
      );
      b.course = c;
      b.dataset.day = d;
      b.onclick = () => openDetail(c, effWeek);
      g.append(b);
    }
  }
  // 下一节课描边
  const nx = findNext(t);
  if (nx && weekOf(nx.date) === w && nx.offset === 0) {
    const i = slotsOnDate(nx.date).courses.indexOf(nx.course);
    const blocks = [...g.querySelectorAll('.block:not(.is-off)')].filter((b) => b.style.gridArea.split(' / ')[1] === String(isoDay(nx.date) + 1));
    blocks[i]?.classList.add('next');
  }

  // 本周校历调休 + 本周不上的课
  const activeNames = new Set(state.data.courses.filter(c => c.weeks.includes(w)).map(c => c.name));
  const absent = [...new Map(state.data.courses.filter((c) => !activeNames.has(c.name)).map((c) => [c.name, c])).values()];
  const notes = [];
  if (weekCalNotes.length) notes.push(`本周校历：${weekCalNotes.join('、')}`);
  if (absent.length) notes.push(`本周不上：${absent.map((c) => `${c.name}（${fmtWeeks(c.weeksText)}）`).join('、')}`);
  if (state.data.extra?.length) notes.push(`没有固定时间：${state.data.extra.join('、')}`);
  $('week-note').textContent = notes.join('。');

  requestAnimationFrame(placeNowLine);
}

/** “现在”线：一条淡线横穿整周，今天这一列加粗并带圆点；线压在课程块下面 */
function placeNowLine() {
  const g = $('grid');
  if (!g) return; // 登录页上课表不在文档里
  for (const n of g.querySelectorAll('.grid-now, .grid-now-all')) n.remove();
  const head = g.querySelector('.g-head.is-today');
  if (!head || !g.offsetParent) return;
  const t = now(), m = minOfDay(t);
  const ps = periods();
  const lab = (n) => g.querySelector(`.g-label[data-n="${n}"]`);
  const gTop = g.getBoundingClientRect().top;
  let y = null;
  for (let i = 0; i < ps.length; i++) {
    const p = ps[i], r = lab(p.n).getBoundingClientRect();
    const s = toMin(p.start), e = toMin(p.end);
    if (m >= s && m <= e) { y = r.top + ((m - s) / (e - s)) * r.height; break; }
    const q = ps[i + 1];
    if (q && m > e && m < toMin(q.start)) {
      const r2 = lab(q.n).getBoundingClientRect();
      y = r.bottom + ((m - e) / (toMin(q.start) - e)) * (r2.top - r.bottom);
      break;
    }
  }
  if (y == null) return;
  const hr = head.getBoundingClientRect(), gr = g.getBoundingClientRect();
  const first = g.querySelector('.g-head[data-day="1"]').getBoundingClientRect();
  const all = el('div', 'grid-now-all');
  all.style.top = y - gTop + 'px';
  all.style.left = first.left - gr.left + 'px';
  g.append(all);
  const line = el('div', 'grid-now');
  line.style.top = y - gTop + 'px';
  line.style.left = hr.left - gr.left + 'px';
  line.style.width = hr.width + 'px';
  line.style.right = 'auto';
  g.append(line);
}

function render() {
  if (!state.data) return;
  renderToday();
  renderWeek();
  const stamp = state.savedAt ? `更新于 ${md(new Date(state.savedAt))} ${hm(new Date(state.savedAt))}` : '';
  $('stamp').textContent = stamp;
  setView(state.view);
  $('stamp-line').textContent = stamp ? `课表${stamp}` : '';
}

// ---------- 考试安排 ----------
function examDaysLeft(ex, t) {
  if (!ex?.date) return null;
  return Math.round((localDate(ex.date) - startOfDay(t)) / DAY_MS);
}
function sortedExams(t) {
  const raw = Array.isArray(state.data?.exams) ? state.data.exams : [];
  const groups = { live: [], upcoming: [], pending: [], past: [] };
  for (const ex of raw) groups[examStatus(ex, isoDate(t), hm(t))].push(ex);
  const { live, upcoming, pending, past } = groups;
  const byTime = (a, b) => `${a.date} ${a.start || ''}`.localeCompare(`${b.date} ${b.start || ''}`);
  upcoming.sort(byTime);
  past.sort((a, b) => byTime(b, a));
  return { live, upcoming, pending, past, all: [...live, ...upcoming, ...pending, ...past] };
}
function examCardNode(ex, t) {
  const li = el('li', 'exam-card');
  const main = el('div', 'exam-main');
  const title = ex.exam && ex.exam !== '期末' && !ex.name.includes(ex.exam) ? `${ex.name}（${ex.exam}）` : ex.name;
  main.append(el('span', 'exam-name', title));
  const days = examDaysLeft(ex, t);
  let meta = '时间与考场尚未公布';
  if (ex.date) {
    const dt = localDate(ex.date);
    const parts = [`${md(dt)} ${DAY_NAMES[isoDay(dt)]}`];
    if (ex.start) parts.push(ex.end ? `${ex.start}–${ex.end}` : ex.start);
    if (ex.campus) parts.push(ex.campus);
    parts.push(ex.room || '考场待公布');
    if (ex.seat) parts.push(`${ex.seat}号`);
    meta = parts.join(' · ');
  }
  main.append(el('span', 'exam-meta', meta));
  let badgeText = '待公布', badgeCls = 'exam-badge is-muted';
  const status = examStatus(ex, isoDate(t), hm(t));
  if (status === 'past') badgeText = '已结束';
  if (status === 'live') { badgeText = '进行中'; badgeCls = 'exam-badge is-soon'; }
  if (status === 'upcoming') {
    if (days === 0) { badgeText = '今天'; badgeCls = 'exam-badge is-soon'; }
    else if (days === 1) { badgeText = '明天'; badgeCls = 'exam-badge is-soon'; }
    else if (days <= 7) { badgeText = `还有 ${days} 天`; badgeCls = 'exam-badge is-soon'; }
    else { badgeText = `还有 ${days} 天`; badgeCls = 'exam-badge'; }
  }
  li.append(main, el('span', badgeCls, badgeText));
  return li;
}
function renderExams(t) {
  const block = $('exams-block');
  const list = $('exams-list');
  if (!block || !list) return;
  const { live, upcoming, pending, all } = sortedExams(t);
  if ($('exams-dialog').open) renderExamDialog();
  const btn = $('open-exams');
  if (btn) btn.textContent = upcoming.length ? `考试 (${upcoming.length})` : '考试';
  if (!all.length) {
    block.hidden = true;
    list.replaceChildren();
    return;
  }
  const preview = [...live, ...upcoming, ...pending].slice(0, 3);
  const shown = preview.length ? preview : all.slice(0, 3);
  $('exams-title').textContent = state.data.examsStale ? '考试安排 · 上次记录' : live.length ? `考试安排 · ${live.length} 场进行中` : upcoming.length ? `近期考试 · ${upcoming.length} 场待考` : `考试安排 · ${all.length} 门`;
  list.replaceChildren(...shown.map((ex) => examCardNode(ex, t)));
  block.hidden = false;
}
function renderExamDialog() {
  const t = now();
  const { all } = sortedExams(t);
  const ol = $('ex-dialog-list');
  $('ex-sub').textContent = state.data.examsStale ? '本次读取失败，以下为上次保存的考试安排。' : '来自教务系统，点「更新课表」即可同步。';
  if (state.data.exams == null) {
    ol.replaceChildren(el('li', 'day-empty', '上次没有读到考试信息，请重新更新课表。'));
  } else if (!all.length && state.data.examsStale) {
    ol.replaceChildren(el('li', 'day-empty', '上次没有考试记录，请更新课表后再确认。'));
  } else if (!all.length) {
    ol.replaceChildren(el('li', 'day-empty', '教务系统里暂时还没有这学期的考试安排；出考场后点「更新课表」即可同步。'));
  } else {
    ol.replaceChildren(...all.map((ex) => examCardNode(ex, t)));
  }
}
function openExamsDialog() {
  renderExamDialog();
  openLayer($('exams-dialog'));
}

// ---------- 导出 .ics 日历（Apple 日历 / macOS / Google 日历） ----------
function icsEsc(s) {
  return String(s || '').replace(/\\/g, '\\\\').replace(/\r?\n/g, '\\n').replace(/,/g, '\\,').replace(/;/g, '\\;');
}
function icsStamp(d, hhmm) {
  const [h, m] = (hhmm || '08:00').split(':').map(Number);
  return `${d.getFullYear()}${String(d.getMonth() + 1).padStart(2, '0')}${String(d.getDate()).padStart(2, '0')}T${String(h).padStart(2, '0')}${String(m).padStart(2, '0')}00`;
}
function icsUtcNow() {
  const d = new Date();
  return `${d.getUTCFullYear()}${String(d.getUTCMonth() + 1).padStart(2, '0')}${String(d.getUTCDate()).padStart(2, '0')}T${String(d.getUTCHours()).padStart(2, '0')}${String(d.getUTCMinutes()).padStart(2, '0')}${String(d.getUTCSeconds()).padStart(2, '0')}Z`;
}
function buildIcs() {
  const mon = termMonday();
  const stamp = icsUtcNow();
  const lines = [
    'BEGIN:VCALENDAR',
    'VERSION:2.0',
    'PRODID:-//USST Timetable//Course Schedule//ZH',
    'CALSCALE:GREGORIAN',
    'METHOD:PUBLISH',
    'X-WR-CALNAME:上理课表',
    'X-WR-TIMEZONE:Asia/Shanghai',
    'BEGIN:VTIMEZONE',
    'TZID:Asia/Shanghai',
    'BEGIN:STANDARD',
    'TZOFFSETFROM:+0800',
    'TZOFFSETTO:+0800',
    'TZNAME:CST',
    'DTSTART:19700101T000000',
    'END:STANDARD',
    'END:VTIMEZONE',
  ];
  let count = 0;
  if (mon) {
    const totalWeeks = maxWeek();
    for (let w = 1; w <= totalWeeks; w++) {
      for (let d = 1; d <= 7; d++) {
        const dt = dateOf(w, d);
        const slot = slotsOnDate(dt);
        for (const c of slot.courses) {
          const tm = timeOf(c);
          if (tm.start === '--:--' || tm.end === '--:--') continue;
          const mk = mustOf(c, slot.week);
          const loc = [c.room, c.campus].filter(Boolean).join(' · ');
          const descParts = [`第 ${slot.week} 周`, `第 ${c.startSection}–${c.endSection} 节`];
          if (c.teacher) descParts.push(c.teacher);
          if (slot.info?.as) descParts.push(slot.info.name || '调休补课');
          if (mk) descParts.push(mustLine(mk));
          lines.push(
            'BEGIN:VEVENT',
            `UID:usst-cls-${isoDate(dt)}-${c.startSection}-${count}@kb.nyqking.top`,
            `DTSTAMP:${stamp}`,
            `DTSTART;TZID=Asia/Shanghai:${icsStamp(dt, tm.start)}`,
            `DTEND;TZID=Asia/Shanghai:${icsStamp(dt, tm.end)}`,
            `SUMMARY:${icsEsc(`${mk ? '[不得翘课] ' : ''}${c.name}`)}`,
            ...(loc ? [`LOCATION:${icsEsc(loc)}`] : []),
            `DESCRIPTION:${icsEsc(descParts.join(' · '))}`,
            'BEGIN:VALARM',
            `TRIGGER:-PT${mk ? 30 : 15}M`,
            'ACTION:DISPLAY',
            `DESCRIPTION:${icsEsc(`${c.name} ${c.room || ''}`.trim())}`,
            'END:VALARM',
            'END:VEVENT',
          );
          count++;
        }
      }
    }
  }
  const exams = Array.isArray(state.data?.exams) ? state.data.exams : [];
  for (const ex of exams) {
    if (!ex?.date || !ex?.start) continue;
    const dt = localDate(ex.date);
    const endTime = ex.end || `${String(Math.min(23, Number(ex.start.split(':')[0]) + 2)).padStart(2, '0')}:${ex.start.split(':')[1] || '00'}`;
    const loc = [ex.room, ex.seat ? `座位 ${ex.seat}` : '', ex.campus].filter(Boolean).join(' · ');
    lines.push(
      'BEGIN:VEVENT',
      `UID:usst-exam-${ex.date}-${count}@kb.nyqking.top`,
      `DTSTAMP:${stamp}`,
      `DTSTART;TZID=Asia/Shanghai:${icsStamp(dt, ex.start)}`,
      `DTEND;TZID=Asia/Shanghai:${icsStamp(dt, endTime)}`,
      `SUMMARY:${icsEsc(`[考试] ${ex.name}${ex.exam ? `（${ex.exam}）` : ''}`)}`,
      ...(loc ? [`LOCATION:${icsEsc(loc)}`] : []),
      'BEGIN:VALARM',
      'TRIGGER:-PT60M',
      'ACTION:DISPLAY',
      `DESCRIPTION:${icsEsc(`考试：${ex.name} ${ex.room || ''}`.trim())}`,
      'END:VALARM',
      'END:VEVENT',
    );
    count++;
  }
  lines.push('END:VCALENDAR', '');
  return { text: lines.join('\r\n'), count };
}
function exportIcs(triggerBtn) {
  if (!state.data) return;
  const { text, count } = buildIcs();
  if (!count) {
    alert('当前课表没有可导出的日程（缺少开学日期或排课）。');
    return;
  }
  const blob = new Blob([text], { type: 'text/calendar;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = '上理课表.ics';
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
  if (triggerBtn) {
    const prev = triggerBtn.textContent;
    triggerBtn.textContent = `已导出 ${count} 条`;
    setTimeout(() => { triggerBtn.textContent = prev; }, 2200);
  }
}

// ---------- 详情 ----------
/** week：从哪一周点进来的，有了它才能只标“这一节” */
let detailCtx = null;
function openDetail(c, week = null) {
  detailCtx = { c, week };
  renderMust(false);
  const tm = timeOf(c);
  $('d-name').textContent = c.name;
  const t = now();
  const today = slotsOnDate(t).courses.includes(c);
  const nx = findNext(t);
  const state0 = today && statusAt(c, t) === 'live' ? '正在上 · ' : nx && nx.course === c && nx.offset === 0 ? '下一节 · ' : '';
  $('d-when').textContent = `${state0}${DAY_NAMES[c.day]} 第 ${c.startSection}–${c.endSection} 节 · ${tm.start}–${tm.end}`;
  $('d-when').classList.toggle('is-now', !!state0);
  const facts = [
    ['地点', [c.room || '未排地点', c.campus].filter(Boolean).join(' · ')],
    ['教师', (c.teacher || '').split(/[,，]/).join('、') || '—'],
    ['学分', c.credit || '—'],
    ['考核', c.assessment || '—'],
    ['教学班', c.classGroup || '—'],
  ];
  const dl = $('d-facts');
  dl.replaceChildren();
  for (const [k, v] of facts) dl.append(el('dt', null, k), el('dd', null, v));

  const curW = weekOf(now());
  const total = Math.max(maxWeek(), ...c.weeks);
  $('d-weeks-label').textContent = `${fmtWeeks(c.weeksText)} · 共 ${c.weeks.length} 周${curW >= 1 && curW <= total ? `，现在是第 ${curW} 周` : ''}`;
  const strip = $('d-weeks');
  strip.replaceChildren();
  for (let i = 1; i <= total; i++) {
    const s = el('span', `wk${c.weeks.includes(i) ? ' on' : ''}${i === curW ? ' cur' : ''}`, String(i));
    strip.append(s);
  }
  openLayer($('detail'));
}
// 点遮罩关掉详情；正在写“不得翘课”时先只退出编辑，免得没写完的理由跟着面板一起丢掉
$('detail').addEventListener('click', (e) => {
  if (e.target !== e.currentTarget) return;
  if (mustEditing()) renderMust(false);
  else e.currentTarget.close();
});
$('detail').addEventListener('cancel', (e) => {
  if (!mustEditing()) return;
  e.preventDefault(); // Esc 第一次只退出编辑
  renderMust(false);
});
const mustEditing = () => !!$('d-must').querySelector('.must-edit');

function btn(cls, text, onclick) {
  const b = el('button', cls, text);
  b.type = 'button'; // 在 method="dialog" 的表单里，默认的 submit 会把详情关掉
  b.onclick = onclick;
  return b;
}

/** 详情里的“不得翘课”：未标记 → 一个按钮；已标记 → 理由卡片；editing → 选范围、写理由 */
function renderMust(editing) {
  const { c, week } = detailCtx;
  const box = $('d-must');
  const m = mustOf(c, week);
  const date = week != null ? dateOf(week, c.day) : null;
  const oneText = week == null ? null : `只这一节 · ${date ? md(date) : `第 ${week} 周`}`;
  box.replaceChildren();

  if (!editing && !m) {
    box.append(btn('must-add', '设为不得翘课', () => renderMust(true)));
    return;
  }
  if (!editing) {
    const card = el('div', 'must-card');
    const head = el('p', 'must-head');
    head.append(el('b', null, '不得翘课'), el('span', null, m.scope === 'all' ? '这门课每一节' : oneText));
    card.append(head, el('p', `must-reason${m.reason ? '' : ' empty'}`, m.reason || '没写理由'));
    const acts = el('div', 'must-actions');
    acts.append(
      btn('text-btn', '取消标记', () => {
        if (m.scope === 'one') delete must.one[oneKey(c, week)];
        else delete must.all[c.name];
        saveMust(); render(); renderMust(false);
      }),
      btn('ghost', '修改', () => renderMust(true)),
    );
    card.append(acts);
    box.append(card);
    return;
  }

  const form = el('div', 'must-edit');
  form.append(el('p', 'must-edit-title', '不得翘课'));
  const scope = el('div', 'must-scope');
  scope.setAttribute('role', 'radiogroup');
  scope.setAttribute('aria-label', '范围');
  const cur = m?.scope || (week == null ? 'all' : 'one');
  for (const [val, text] of [['one', oneText], ['all', '这门课每一节']]) {
    if (!text) continue;
    const lab = el('label');
    const r = el('input');
    Object.assign(r, { type: 'radio', name: 'must-scope', value: val, checked: val === cur });
    lab.append(r, el('span', null, text));
    scope.append(lab);
  }
  const ta = el('textarea', 'must-input');
  Object.assign(ta, { maxLength: 60, rows: 2, placeholder: '理由（可以不写），比如：要点名、期中前划重点', value: m?.reason || '' });
  ta.setAttribute('aria-label', '理由');
  const acts = el('div', 'must-actions');
  acts.append(
    btn('text-btn', '取消', () => renderMust(false)),
    btn('primary', '保存', () => {
      const val = scope.querySelector('input:checked')?.value || 'all';
      const reason = ta.value.trim().replace(/\s+/g, ' ');
      if (week != null) delete must.one[oneKey(c, week)];
      if (val === 'one') {
        // 从“每一节”改成“只这一节”：整门课的标记就不要了
        if (m?.scope === 'all') delete must.all[c.name];
        must.one[oneKey(c, week)] = reason;
      } else {
        must.all[c.name] = reason;
      }
      saveMust(); render(); renderMust(false);
    }),
  );
  form.append(scope, ta, acts);
  box.append(form);
  ta.focus({ preventScroll: true });
}

// 首页双设备实景展示 + 滚动驱动与视口入场动画
const SHOWCASE_CAPTIONS = {
  today: '打开即看正在上或下一节：大号教室、实时倒计时与节次尺，电脑和手机一眼看清。',
  week: '电脑端一屏总览整周并随时点开课程详情；手机端按上午、下午、晚间拆成独立玻璃卡片，左右轻扫翻页。',
  must: '标为“不得翘课”后，卡片与课表自动切换警示红；安卓端支持课前强提醒与深色模式流光警示。',
  widgets: '安卓 App 内置 5 种样式小组件——曜石微光、极简方块、今日日程、迷你周视图，不用打开软件也能看课。',
};
let showcaseBound = false;
let motionBound = false;
let updateLandingMotion = () => {};

function initLandingShowcase() {
  const landing = sections.landing;
  const root = $('landing-showcase');
  if (!landing || !root) return;

  if (!showcaseBound) {
    showcaseBound = true;
    const tabsWrap = root.querySelector('.showcase-tabs');
    const pill = tabsWrap?.querySelector('.tab-pill');
    const tabs = [...root.querySelectorAll('.showcase-tabs [role="tab"]')];
    const shots = [...root.querySelectorAll('.shot')];
    const caption = $('showcase-caption');
    let captionTimer = 0;

    const placePill = (btn) => {
      if (!tabsWrap || !pill || !btn) return;
      pill.style.width = `${btn.offsetWidth}px`;
      pill.style.transform = `translateX(${btn.offsetLeft}px)`;
      tabsWrap.classList.add('has-pill');
    };

    const setScene = (scene, animateCaption = true) => {
      root.dataset.scene = scene;
      let activeTab = tabs[0];
      for (const t of tabs) {
        const isOn = t.dataset.scene === scene;
        t.setAttribute('aria-selected', String(isOn));
        if (isOn) activeTab = t;
      }
      placePill(activeTab);
      for (const img of shots) {
        const active = (img.dataset.scenes || '').split(',').includes(scene);
        img.classList.toggle('is-active', active);
      }
      if (caption && SHOWCASE_CAPTIONS[scene]) {
        clearTimeout(captionTimer);
        if (!animateCaption || matchMedia('(prefers-reduced-motion: reduce)').matches) {
          caption.textContent = SHOWCASE_CAPTIONS[scene];
        } else {
          caption.classList.add('is-swapping');
          captionTimer = setTimeout(() => {
            caption.textContent = SHOWCASE_CAPTIONS[scene];
            caption.classList.remove('is-swapping');
          }, 150);
        }
      }
    };

    for (const t of tabs) {
      t.addEventListener('click', () => setScene(t.dataset.scene));
      t.addEventListener('keydown', (e) => {
        if (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight') return;
        e.preventDefault();
        const idx = (tabs.indexOf(t) + (e.key === 'ArrowRight' ? 1 : -1) + tabs.length) % tabs.length;
        tabs[idx].focus();
        setScene(tabs[idx].dataset.scene);
      });
    }

    // 桌面指针微交互：阻尼插值驱动 3D 视差，移入/移动/离开都平滑过渡，避免边缘突跳抽搐
    const stage = root.querySelector('.device-stage');
    if (stage && matchMedia('(hover: hover) and (pointer: fine)').matches && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
      let tx = 0, ty = 0, cx = 0, cy = 0, hovering = false, raf = 0, lastT = 0;
      const step = (ts) => {
        const dt = Math.min(0.05, lastT ? (ts - lastT) / 1000 : 1 / 60);
        lastT = ts;
        // 悬停时跟手柔和，离开时以更舒缓的阻尼回中
        const k = 1 - Math.exp(-dt * (hovering ? 8 : 5.2));
        cx += (tx - cx) * k;
        cy += (ty - cy) * k;
        if (Math.abs(tx - cx) < 0.001 && Math.abs(ty - cy) < 0.001) {
          cx = tx; cy = ty; raf = 0; lastT = 0;
        } else {
          raf = requestAnimationFrame(step);
        }
        root.style.setProperty('--mx', cx.toFixed(4));
        root.style.setProperty('--my', cy.toFixed(4));
      };
      const wake = () => { if (!raf) { lastT = 0; raf = requestAnimationFrame(step); } };
      stage.addEventListener('pointermove', (e) => {
        const r = stage.getBoundingClientRect();
        hovering = true;
        tx = Math.max(-1, Math.min(1, ((e.clientX - r.left) / r.width - 0.5) * 2));
        ty = Math.max(-1, Math.min(1, ((e.clientY - r.top) / r.height - 0.5) * 2));
        wake();
      });
      const resetTilt = () => { hovering = false; tx = 0; ty = 0; wake(); };
      stage.addEventListener('pointerleave', resetTilt);
      stage.addEventListener('pointercancel', resetTilt);
      addEventListener('blur', resetTilt);
    }

    addEventListener('resize', () => {
      if (!sections.landing.isConnected) return;
      const cur = tabs.find((t) => t.getAttribute('aria-selected') === 'true') || tabs[0];
      placePill(cur);
    });
    requestAnimationFrame(() => setScene(root.dataset.scene || 'today', false));
  } else {
    const cur = root.querySelector('.showcase-tabs [aria-selected="true"]');
    const pill = root.querySelector('.tab-pill');
    if (cur && pill) {
      requestAnimationFrame(() => {
        pill.style.width = `${cur.offsetWidth}px`;
        pill.style.transform = `translateX(${cur.offsetLeft}px)`;
      });
    }
  }

  initLandingMotion();
  initLandingExtras();
  initLandingFaq();
}

let faqBound = false;
function initLandingFaq() {
  if (faqBound) return;
  faqBound = true;
  const items = [...document.querySelectorAll('.faq-item')];
  for (const item of items) {
    const summary = item.querySelector('summary');
    const body = item.querySelector('.faq-body');
    if (!summary || !body) continue;
    item.classList.add('has-anim');
    if (item.open) item.classList.add('is-open');

    let closeTimer = 0;
    // 连点标题时阻止浏览器触发双击/三击选词
    summary.addEventListener('mousedown', (e) => { if (e.detail > 1) e.preventDefault(); });
    summary.addEventListener('click', (e) => {
      e.preventDefault();
      if (matchMedia('(prefers-reduced-motion: reduce)').matches) {
        item.open = !item.open;
        item.classList.toggle('is-open', item.open);
        return;
      }
      if (item.classList.contains('is-open')) {
        item.classList.remove('is-open');
        clearTimeout(closeTimer);
        closeTimer = setTimeout(() => {
          if (!item.classList.contains('is-open')) item.open = false;
        }, 360);
      } else {
        clearTimeout(closeTimer);
        if (!item.open) {
          item.open = true;
          void body.offsetHeight;
        }
        item.classList.add('is-open');
      }
    });
    body.addEventListener('transitionend', (e) => {
      if (e.target === body && e.propertyName === 'grid-template-rows' && !item.classList.contains('is-open')) {
        clearTimeout(closeTimer);
        item.open = false;
      }
    });
  }
}

// ---- 首页 1.8 – 1.9 新功能和设计语言板块里能动手的部分 ----
let extrasBound = false;

// 示意用的一周课（星期 1–5，第几节到第几节），和 App 里“对比空闲”的算法一致
const FREE_PEOPLE = {
  me: [[1, 3, 5], [1, 11, 13], [2, 3, 4], [2, 6, 7], [3, 1, 2], [3, 3, 5], [3, 11, 12], [4, 1, 2], [4, 3, 5], [5, 1, 2], [5, 3, 5]],
  li: [[1, 1, 2], [2, 3, 4], [3, 6, 7], [4, 3, 4], [5, 1, 2], [2, 11, 13]],
  wang: [[1, 6, 7], [2, 8, 10], [4, 6, 7], [5, 8, 9], [3, 8, 9]],
};
const FREE_NAMES = { li: '室友小李', wang: '小王' };
const FREE_PERIODS = [
  ['08:00', '08:40'], ['08:45', '09:25'], ['09:45', '10:25'], ['10:30', '11:10'], ['11:15', '11:55'],
  ['13:00', '13:40'], ['13:45', '14:25'], ['14:45', '15:25'], ['15:30', '16:10'], ['16:15', '16:55'],
  ['18:00', '18:40'], ['18:45', '19:25'], ['19:30', '20:10'],
];
const FREE_DAYS = ['', '周一', '周二', '周三', '周四', '周五'];
// 午休、晚饭（相隔 30 分钟以上）把一天断成三段
const FREE_BREAK_AFTER = new Set([5, 10]);

// 元素被入场动画标成 is-shown 时调用一次（没有入场动画时立即调用）
function whenShown(el, fn) {
  if (!el) return;
  if (el.classList.contains('is-shown') || !sections.landing?.classList.contains('is-anim-ready')) return fn();
  const mo = new MutationObserver(() => {
    if (!el.classList.contains('is-shown')) return;
    mo.disconnect();
    fn();
  });
  mo.observe(el, { attributes: true, attributeFilter: ['class'] });
}

function initLandingExtras() {
  if (extrasBound) return;
  extrasBound = true;
  const animated = sections.landing?.classList.contains('is-anim-ready');

  // 1. 对比空闲：点人名，格子和结论一起变
  const grid = $('free-grid');
  const answer = $('free-answer');
  const list = $('free-list');
  const chips = [...document.querySelectorAll('.free-chip[data-person]')];
  if (grid && answer && list) {
    const cells = [];
    grid.replaceChildren();
    grid.append(Object.assign(document.createElement('span'), { className: 'fg-h' }));
    for (let d = 1; d <= 5; d++) grid.append(Object.assign(document.createElement('span'), { className: 'fg-h', textContent: FREE_DAYS[d].slice(1) }));
    for (let n = 1; n <= 13; n++) {
      grid.append(Object.assign(document.createElement('span'), { className: 'fg-n', textContent: String(n) }));
      const row = [];
      for (let d = 1; d <= 5; d++) {
        const c = Object.assign(document.createElement('span'), { className: 'fg-c' });
        // 入场时按斜线一波一波填上
        c.style.setProperty('--d', String((n - 1) * 32 + (d - 1) * 70));
        grid.append(c);
        row.push(c);
      }
      cells.push(row);
      if (FREE_BREAK_AFTER.has(n)) grid.append(Object.assign(document.createElement('span'), { className: 'fg-gap' }));
    }
    const busy = (who, d, n) => FREE_PEOPLE[who].some(([day, a, b]) => day === d && n >= a && n <= b);
    const render = () => {
      const people = ['me', ...chips.filter((c) => c.getAttribute('aria-pressed') === 'true').map((c) => c.dataset.person)];
      const blocks = [];
      for (let d = 1; d <= 5; d++) {
        let start = 0;
        for (let n = 1; n <= 14; n++) {
          const count = n <= 13 ? people.filter((p) => busy(p, d, n)).length : -1;
          if (n <= 13) {
            const cell = cells[n - 1][d - 1];
            cell.classList.toggle('is-free', count === 0);
            cell.classList.toggle('is-all', people.length > 1 && count === people.length);
            cell.textContent = count > 0 && count < people.length ? String(count) : '';
          }
          if (count === 0 && !start) start = n;
          const ends = count !== 0 || FREE_BREAK_AFTER.has(n);
          if (start && ends) {
            const last = count === 0 ? n : n - 1;
            if (last > start) blocks.push({ d, a: start, b: last });
            start = 0;
          }
        }
      }
      const who = people.length === 1 ? '我自己' : `我和${people.slice(1).map((p) => FREE_NAMES[p]).join('、')}`;
      const text = (b) => `${FREE_DAYS[b.d]} ${FREE_PERIODS[b.a - 1][0]}–${FREE_PERIODS[b.b - 1][1]}`;
      answer.textContent = blocks.length
        ? `${who}：这周有 ${blocks.length} 段连续两节以上都空着。`
        : `${who}：这周没有大家都空着的连续两节。`;
      list.replaceChildren(...blocks.slice(0, 4).map((b) => Object.assign(document.createElement('li'), { textContent: text(b) })));
      if (blocks.length > 4) list.append(Object.assign(document.createElement('li'), { textContent: `还有 ${blocks.length - 4} 段` }));
    };
    for (const chip of chips) {
      chip.addEventListener('click', () => {
        chip.setAttribute('aria-pressed', chip.getAttribute('aria-pressed') === 'true' ? 'false' : 'true');
        render();
      });
    }
    render();
    // 波浪走完以后，切换人名时格子不再带延迟
    whenShown($('free-demo'), () => setTimeout(() => grid.classList.add('is-settled'), animated ? 1500 : 0));
  }

  // 2. 状态栏胶囊：一节 130 分钟的课，进度按现在的分钟数走（每 10 秒走一格，方便看到它在动）
  const ring = $('island-ring');
  const fill = $('island-fill');
  const left = $('island-left');
  if (ring && fill && left) {
    let done = 47;
    const tick = () => {
      const p = done / 130;
      ring.style.setProperty('--to', p.toFixed(3));
      fill.style.width = `${(p * 100).toFixed(1)}%`;
      left.textContent = `还剩 ${130 - done} 分钟`;
    };
    tick();
    if (!matchMedia('(prefers-reduced-motion: reduce)').matches) {
      setInterval(() => { done = done >= 129 ? 47 : done + 1; tick(); }, 10000);
    }
  }

  // 3. 底部切换条：点哪边，滑块带着弹簧滑过去
  const dock = document.querySelector('.dock-demo');
  if (dock) {
    let touched = false;
    const go = (i) => {
      dock.dataset.at = String(i);
      for (const o of dock.querySelectorAll('[data-dock]')) o.setAttribute('aria-selected', String(o.dataset.dock === String(i)));
    };
    for (const b of dock.querySelectorAll('[data-dock]')) {
      b.addEventListener('click', () => { touched = true; go(b.dataset.dock); });
    }
    // 第一次看到时自己来回滑一次，演示弹簧落位；用户先点了就不打扰
    if (animated) {
      whenShown(dock.closest('.dl-cell'), () => {
        setTimeout(() => { if (!touched) go(1); }, 900);
        setTimeout(() => { if (!touched) go(0); }, 2300);
      });
    }
  }

  if (!animated) return;

  // 4. 「三教710」一个字一个字落位
  const room = document.querySelector('.sp-room');
  if (room && !room.querySelector('.ch')) {
    const text = room.textContent;
    room.setAttribute('aria-label', text);
    room.replaceChildren(...[...text].map((ch, i) => {
      const span = Object.assign(document.createElement('span'), { className: 'ch', textContent: ch });
      span.setAttribute('aria-hidden', 'true');
      span.style.setProperty('--i', String(i));
      return span;
    }));
  }

  // 5. 字号从 0 数上来
  const nums = [...document.querySelectorAll('.dl-scale b')];
  const targets = nums.map((b) => Number(b.textContent));
  nums.forEach((b) => { b.textContent = '0'; });
  whenShown(document.querySelector('.dl-type'), () => {
    const start = performance.now();
    const step = (t) => {
      const k = Math.min(1, (t - start - 250) / 900);
      const e = k <= 0 ? 0 : 1 - (1 - k) ** 3;
      nums.forEach((b, i) => { b.textContent = String(Math.round(targets[i] * e)); });
      if (k < 1) requestAnimationFrame(step);
    };
    requestAnimationFrame(step);
  });
}

function initLandingMotion() {
  const landing = sections.landing;
  const bar = document.querySelector('.bar');
  if (!landing || matchMedia('(prefers-reduced-motion: reduce)').matches) return;

  landing.classList.remove('is-hero-in');
  void landing.offsetWidth;
  landing.classList.add('is-hero-in');

  const reveals = [...landing.querySelectorAll('[data-reveal]')];
  const scrubs = [...landing.querySelectorAll('[data-scrub]')];
  const showcase = $('landing-showcase');

  if ('IntersectionObserver' in window) {
    landing.classList.add('is-anim-ready');
    const io = new IntersectionObserver((entries) => {
      for (const e of entries) {
        if (!e.isIntersecting) continue;
        e.target.classList.add('is-shown');
        io.unobserve(e.target);
      }
    }, { threshold: 0.12, rootMargin: '0px 0px -6% 0px' });
    for (const n of reveals) {
      if (n.classList.contains('is-shown')) continue;
      if (n.getBoundingClientRect().top < innerHeight * 0.92) n.classList.add('is-shown');
      else io.observe(n);
    }
  }

  const clamp01 = (v) => (v < 0 ? 0 : v > 1 ? 1 : v);

  updateLandingMotion = () => {
    if (!landing.isConnected) {
      bar?.classList.remove('has-progress');
      bar?.style.setProperty('--scroll-p', '0');
      return;
    }
    const maxScroll = Math.max(1, document.documentElement.scrollHeight - innerHeight);
    const sp = clamp01(scrollY / maxScroll);
    bar?.classList.toggle('has-progress', scrollY > 12);
    bar?.style.setProperty('--scroll-p', sp.toFixed(4));

    // 双设备台 3D 抬升与前后视差：从顶部开始滚到它落进视野中心时完整抬平（0 → 1）
    if (showcase) {
      const rect = showcase.getBoundingClientRect();
      const topAbs = rect.top + scrollY;
      const enterP = clamp01(scrollY / Math.max(220, topAbs - innerHeight * 0.16));
      const exitP = clamp01((-rect.top) / Math.max(240, rect.height));
      showcase.style.setProperty('--stage-p', enterP.toFixed(3));
      showcase.style.setProperty('--stage-exit', exitP.toFixed(3));
    }

    // Bento 内手机与桌面框随滚动进度平滑推进
    for (const card of scrubs) {
      const rect = card.getBoundingClientRect();
      const p = clamp01((innerHeight * 0.98 - rect.top) / Math.max(240, innerHeight * 0.62));
      card.style.setProperty('--p', p.toFixed(3));
    }

    // 兜底：快速滚动时确保所有进入视口的元素都能触发入场
    for (const n of reveals) {
      if (!n.classList.contains('is-shown') && n.getBoundingClientRect().top < innerHeight * 0.95) {
        n.classList.add('is-shown');
      }
    }
  };

  if (!motionBound) {
    motionBound = true;
    let raf = 0;
    const tick = () => { raf = 0; updateLandingMotion(); };
    const schedule = () => { if (!raf) raf = requestAnimationFrame(tick); };
    addEventListener('scroll', schedule, { passive: true });
    addEventListener('resize', schedule);
  }
  updateLandingMotion();
}

// ---------- 登录、预览与撤销 ----------
const loginForm = $('login-form');
const undoStatus = el('p');
undoStatus.setAttribute('role', 'status');
const undoButton = btn('ghost', '撤销本次更新', () => {
  try {
    if (!updates.undo()) return;
    showApp();
    undoStatus.textContent = '已恢复上次更新前的课表和更新时间。';
  } catch (ex) { undoStatus.textContent = ex.message; }
});
undoButton.id = 'undo-update';
undoButton.hidden = true;
$('change-summary').after(undoButton, undoStatus);

function cancelLogin() {
  updates.cancel();
  sections.login.querySelector('#password').value = '';
  sections.login.querySelector('#update-preview')?.remove();
  sections.login.setAttribute('aria-labelledby', 'login-title');
  loginForm.hidden = false;
}

function acceptSchedule(error) {
  try {
    if (!updates.confirm()) return;
  } catch (ex) {
    error.textContent = ex.message;
    error.hidden = false;
    return;
  }
  if (!state.changes) {
    Object.assign(must, { all: {}, one: {} });
    saveMust();
    for (const id of ['account', 'account-stamp', 'changes', 'change-summary']) {
      sections.app.querySelector('#' + id).replaceChildren();
    }
    undoButton.hidden = true;
  }
  undoStatus.textContent = updates.canUndo() ? '仅可撤销最近一次更新，刷新或关闭页面后失效。' : '';
  // 进登录页时记过一条历史就退回去；直接打开 #login 的就地换掉地址。
  appScrollY = 0;
  if (history.state?.login) history.back();
  else {
    history.replaceState(null, '', location.pathname + location.search);
    showApp();
  }
}

function showPreview({ data, changes }) {
  const preview = el('section', 'login-form');
  preview.id = 'update-preview';
  const title = el('h1', '', '预览课表更新');
  title.id = 'preview-title';
  title.tabIndex = -1;
  preview.append(title);
  if (changes) {
    const added = changes.filter(c => c.action === '新增').length;
    const summary = changes.length ? `新增 ${added} 条，移除 ${changes.length - added} 条。确认前不会改动本机课表。`
      : '排课没有变化。确认后仍会保存本次读取到的校历和考试安排。';
    preview.append(el('p', 'login-sub', summary));
    if (changes.length) {
      const box = el('div', 'study');
      const list = el('ul');
      list.id = 'preview-changes';
      list.tabIndex = 0;
      list.setAttribute('aria-label', '排课变化');
      list.replaceChildren(...changeRows(changes));
      box.append(list);
      preview.append(box);
    }
  } else {
    const { xnm, xqm } = data.term;
    const term = `${xnm} 学年第 ${{3:1,12:2,16:3}[xqm] || xqm} 学期`;
    preview.append(el('p', 'login-sub', `${term}，共 ${data.courses.length} 条排课。账号或学期已改变，确认后会替换本机课表并清除课程标记，不能撤销。`));
  }
  if (data.examsStale) preview.append(el('p', 'fine', '考试安排未读到，将保留上次记录。'));
  else if (!data.exams) preview.append(el('p', 'fine', '本次未读到考试安排。'));
  const error = el('p', 'form-error');
  error.setAttribute('role', 'alert');
  error.hidden = true;
  preview.append(error, btn('primary', changes ? '确认更新' : '确认替换', () => acceptSchedule(error)),
    btn('text-btn login-back', '取消，保留原课表', () => $('cancel').click()));
  loginForm.hidden = true;
  sections.login.append(preview);
  sections.login.setAttribute('aria-labelledby', title.id);
  title.focus({ preventScroll: true });
  scrollTo({ top: 0 });
}
loginForm.addEventListener('submit', async (e) => {
  e.preventDefault();
  if (!loginForm.isConnected || loginForm.hidden || $('submit').disabled) return;
  const username = $('username').value.trim();
  const password = $('password').value;
  const err = $('form-error');
  // 没填的框标红，焦点落到第一个没填的框上
  $('username').setAttribute('aria-invalid', String(!username));
  $('password').setAttribute('aria-invalid', String(!password));
  if (!username || !password) {
    err.textContent = !username && !password ? '请填写学号和密码。' : !username ? '请填写学号。' : '请填写密码。';
    err.hidden = false;
    (!username ? $('username') : $('password')).focus();
    return;
  }
  const submit = $('submit');
  const signal = updates.begin();
  const label = submit.textContent;
  submit.disabled = $('username').disabled = $('password').disabled = true;
  submit.textContent = '正在登录学校系统…';
  err.hidden = true;
  try {
    const res = await fetch('api/schedule', {
      signal,
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password }),
    });
    const body = await res.json().catch(() => null);
    if (signal.aborted) return;
    if (!res.ok) throw new Error(body?.message || `课表服务出错了（${res.status}）`);
    $('password').value = '';
    const preview = updates.preview(signal, username, body);
    if (!preview) return;
    if (state.data) showPreview(preview);
    else acceptSchedule(err);
  } catch (ex) {
    if (signal.aborted) return;
    err.textContent = ex instanceof TypeError ? '连不上课表服务器，请检查网络后再试。' : ex.message;
    err.hidden = false;
  } finally {
    if (!signal.aborted) {
      submit.disabled = $('username').disabled = $('password').disabled = false;
      submit.textContent = label;
    }
  }
});

// ---------- 返回键 ----------
// 进登录页、“更新课表”页和打开弹层时各记一条历史：浏览器返回、安卓侧滑只退一层，
// 不会从课表直接退回首页或退出装到桌面的应用。
let layerClosing = false;
function openLayer(dlg) {
  dlg.showModal();
  history.pushState({ ...history.state, layer: dlg.id }, '');
}
for (const dlg of [$('detail'), $('install-guide'), $('exams-dialog')]) {
  // 用关闭按钮、遮罩或 Esc 关掉时，把为它记的那条历史也退掉
  dlg.addEventListener('close', () => {
    if (history.state?.layer !== dlg.id) return;
    layerClosing = true;
    history.back();
  });
}
$('exams-dialog')?.addEventListener('click', (e) => { if (e.target === e.currentTarget) e.currentTarget.close(); });
$('open-exams').onclick = $('exams-all').onclick = $('app-exams-go').onclick = openExamsDialog;
$('export-ics').onclick = function () { exportIcs(this); };
$('app-ics-go').onclick = function () { exportIcs(this); };
let appScrollY = 0;
function backToApp() {
  showApp();
  scrollTo({ top: appScrollY });
}
const goLogin = () => { history.pushState({ login: true }, '', '#login'); showLogin(); };
$('go-login').onclick = $('go-login-end').onclick = goLogin;
for (const b of document.querySelectorAll('.js-login-go')) b.onclick = goLogin;
addEventListener('popstate', () => {
  if (location.hash !== '#login') cancelLogin();
  if (layerClosing) { layerClosing = false; return; } // 上面关弹层时自己退的那一步
  const open = document.querySelector('dialog[open]');
  if (open) { open.close(); return; } // 返回键：只关掉最上面的弹层
  if (state.data) {
    if (location.hash === '#login') showLogin({ canCancel: true });
    else if (!sections.app.isConnected) backToApp();
    return;
  }
  location.hash === '#login' ? showLogin() : showLanding();
});
$('jump-rooms').onclick = () => {
  $('rooms-heading').focus();
  $('rooms-heading').scrollIntoView({ block: 'start' });
};
$('tool-exams').onclick = openExamsDialog;
$('tool-export').onclick = function () { exportIcs(this); };
$('appearance').onchange = e => {
  const value = e.target.value;
  try { localStorage.setItem(THEME_KEY, value); } catch {}
  applyTheme(value);
};
$('update-now').onclick = $('refresh').onclick = () => {
  appScrollY = scrollY;
  history.pushState({ login: true }, '', '#login');
  showLogin({ canCancel: true });
};
$('logout').onclick = () => {
  if (!confirm('退出后会删除这台设备上保存的课表和“不得翘课”标记，下次需要重新登录。')) return;
  updates.clear();
  storedSchedule = null;
  undoStatus.textContent = '';
  undoButton.hidden = true;
  loginForm.reset();
  try { localStorage.removeItem(STORE_KEY); localStorage.removeItem(MUST_KEY); } catch {}
  Object.assign(must, { all: {}, one: {} });
  Object.assign(state, { data: null, username: '', savedAt: null, week: null, changes: null, view: 'today' });
  toolsData = null;
  resetTools();
  $('changes').replaceChildren();
  $('account').textContent = '';
  for (const note of document.querySelectorAll('.auth-note')) note.textContent = '';
  syncNative();
  history.replaceState(null, '', location.pathname + location.search);
  showLanding();
};
for (const b of document.querySelectorAll('.tabs button')) b.onclick = () => { setView(b.dataset.view); scrollTo({ top: 0 }); };
$('prev').onclick = () => { state.week = clampWeek(state.week - 1); renderWeek(); };
$('next').onclick = () => { state.week = clampWeek(state.week + 1); renderWeek(); };
$('this-week').onclick = () => { state.week = defaultWeek(now()); renderWeek(); };

addEventListener('scroll', () => { document.querySelector('.bar').classList.toggle('scrolled', scrollY > 4); updateFloat(); }, { passive: true });
addEventListener('resize', () => requestAnimationFrame(() => { placeNowLine(); updateFloat(); }));
// 停在页面上时每分钟刷新一次“现在”
function tick() {
  if (document.hidden || !state.data || !sections.app.isConnected) return;
  const t = now();
  const grid = $('grid');
  if (grid.dataset.date !== isoDate(t)) {
    const before = localDate(grid.dataset.date);
    if (state.week === defaultWeek(before)) state.week = defaultWeek(t);
    return render();
  }
  renderToday();
  if (weekOf(t) !== state.week) return;
  const next = findNext(t);
  for (const b of grid.querySelectorAll('.block:not(.is-off)')) {
    if (+b.dataset.day !== isoDay(t)) continue;
    const status = statusAt(b.course, t);
    b.classList.toggle('live', status === 'live');
    b.classList.toggle('done', status === 'done');
    b.classList.toggle('next', next?.offset === 0 && next.course === b.course);
  }
  placeNowLine();
}
function minuteTimer() {
  setTimeout(() => { minuteTimer(); tick(); }, 60050 - Date.now() % 60000);
}
minuteTimer();
document.addEventListener('visibilitychange', tick);

// ---------- 装到手机桌面 ----------
// 安卓手机推荐下载安卓 App（android/，多一个桌面小组件），点“下载”先弹安装步骤；
// iPhone 的 Safari 只能教用户点“分享 → 添加到主屏幕”；微信、QQ 内置浏览器下载不了安装包，要先换到浏览器里。
const INSTALL_KEY = 'usst-kb:install-dismissed';
const ua = navigator.userAgent;
const inNativeApp = !!nativeApp || /\bUsstKbApp\//.test(ua);
const nativeUpdates = typeof window.KbUpdates?.postMessage === 'function' ? window.KbUpdates : null;
const isIOS = /iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1);
const isAndroid = !isIOS && /Android/i.test(ua);
const isInApp = /MicroMessenger|\bQQ\/|DingTalk|Weibo/i.test(ua);
const isMobile = isIOS || isAndroid;
const isStandalone = () => matchMedia('(display-mode: standalone)').matches || navigator.standalone === true;
let installEvent = null;
let installTimer = null;

addEventListener('beforeinstallprompt', (e) => {
  e.preventDefault();
  installEvent = e;
  maybeShowInstall();
});
addEventListener('appinstalled', () => {
  try { localStorage.setItem(INSTALL_KEY, String(Date.now() + 3650 * DAY_MS)); } catch {}
  hideInstall();
});

function installDismissed() {
  try { return Date.now() - Number(localStorage.getItem(INSTALL_KEY) || 0) < 14 * DAY_MS; } catch { return false; }
}

function maybeShowInstall() {
  clearTimeout(installTimer);
  // 安卓上已经“添加到主屏幕”的网页版也照样推荐 App：它才有小组件
  if (!isMobile || inNativeApp || (isStandalone() && !isAndroid) || installDismissed()) return hideInstall();
  if (!sections.landing.isConnected && !sections.app.isConnected) return hideInstall();
  $('install-title').textContent = isAndroid ? '下载安卓 App' : '装到手机桌面';
  $('install-sub').textContent = isAndroid
    ? (isInApp ? '先在浏览器里打开，再下载安装' : '桌面小组件显示下一节课')
    : (isInApp ? '先在浏览器里打开，再装到桌面' : '像 App 一样打开，没网也能看课表');
  $('install-go').textContent = isAndroid ? '下载' : '安装';
  // 等首页的课表飞入动画走完再出来，不抢第一眼
  installTimer = setTimeout(() => {
    $('install').hidden = false;
    document.body.classList.add('has-install');
  }, sections.landing.isConnected ? 2400 : 1200);
}

function hideInstall() {
  clearTimeout(installTimer);
  $('install').hidden = true;
  document.body.classList.remove('has-install');
}

const SHARE_ICO = '<svg class="ig-ico" viewBox="0 0 20 20" width="18" height="18" aria-hidden="true"><path d="M10 2.5v10M6.5 6 10 2.5 13.5 6" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/><path d="M6 8.5H4.5v9h11v-9H14" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/></svg>';
const ADD_ICO = '<svg class="ig-ico" viewBox="0 0 20 20" width="18" height="18" aria-hidden="true"><rect x="3" y="3" width="14" height="14" rx="3" fill="none" stroke="currentColor" stroke-width="1.6"/><path d="M10 6.5v7M6.5 10h7" stroke="currentColor" stroke-width="1.6" stroke-linecap="round"/></svg>';

function installSteps(androidDownload) {
  if (isInApp) return {
    title: '先换到浏览器里打开',
    steps: [
      '点右上角的 <strong>···</strong>',
      `选 <strong>${isIOS ? '在 Safari 中打开' : '在浏览器中打开'}</strong>`,
      `在浏览器里再点 <strong>${androidDownload ? '下载安卓 App' : '安装'}</strong>`,
    ],
  };
  if (androidDownload) return {
    title: '下载安卓 App',
    apk: true,
    steps: [
      `点下面的 <strong>下载最新版 APK</strong>${isAndroid ? '' : '，把下载的文件传到安卓手机上'}`,
      '下载完点 <strong>打开</strong> 安装<small>第一次装要允许浏览器“安装未知应用”</small>',
      '打开上理课表登录一次，再回到桌面，长按空白处选 <strong>小组件</strong>（华为、荣耀叫 <strong>卡片</strong>），找到上理课表的“下一节课”',
    ],
    note: 'App 里就是这个网页，课表同样只存在手机上。不想装的话，也可以在浏览器菜单里选“添加到主屏幕”，只是没有小组件。',
  };
  if (isIOS) return {
    title: '添加到主屏幕',
    steps: [
      `点浏览器的 <strong>分享</strong> 按钮 ${SHARE_ICO}<small>Safari 在屏幕底部；iPhone 上的 Chrome、Edge 在地址栏右边</small>`,
      `在菜单里往下翻，选 <strong>添加到主屏幕</strong> ${ADD_ICO}`,
      '点右上角的 <strong>添加</strong>，桌面上就有上理课表了',
    ],
  };
  return {
    title: '添加到桌面',
    steps: [
      '打开浏览器的菜单<small>一般是右上角的三个点，或者底部的三条横线</small>',
      '选 <strong>添加到主屏幕</strong>、<strong>添加到桌面</strong> 或 <strong>安装应用</strong>',
      '确认添加，桌面上就有上理课表了',
    ],
  };
}

function openInstallGuide(androidDownload) {
  const { title, steps, apk, note } = installSteps(androidDownload);
  $('ig-title').textContent = title;
  $('ig-steps').innerHTML = steps.map((h) => `<li><span>${h}</span></li>`).join('');
  $('ig-download').hidden = !apk;
  $('ig-ok').hidden = !!apk;
  $('ig-note').textContent = note || '';
  $('ig-note').hidden = !note;
  openLayer($('install-guide'));
}

$('install-go').onclick = async () => {
  if (installEvent && !isAndroid) {
    const e = installEvent;
    installEvent = null;
    await e.prompt();
    const { outcome } = await e.userChoice;
    if (outcome === 'accepted') hideInstall();
    return;
  }
  openInstallGuide(isAndroid);
};
for (const [container, action] of [['landing-apk', 'landing-apk-go'], ['app-download', 'app-download-go']]) {
  $(container).hidden = !nativeUpdates && (inNativeApp || isIOS);
  $(action).textContent = nativeUpdates ? '检查 App 更新' : '下载安卓 App';
  $(action).onclick = () => nativeUpdates ? nativeUpdates.postMessage('check') : openInstallGuide(true);
}
for (const b of document.querySelectorAll('.js-apk-go')) {
  b.onclick = () => nativeUpdates ? nativeUpdates.postMessage('check') : openInstallGuide(true);
}
$('install-x').onclick = () => {
  try { localStorage.setItem(INSTALL_KEY, String(Date.now())); } catch {}
  hideInstall();
};
$('install-guide').addEventListener('click', (e) => { if (e.target === e.currentTarget) e.currentTarget.close(); });

// ---------- 启动 ----------
async function loadCalendar() {
  try {
    const r = await fetch('calendar.json');
    if (r.ok) {
      const body = await r.json();
      if (!body?.days || typeof body.days !== 'object') return;
      const old = now();
      const follow = state.data && state.week === defaultWeek(old);
      state.holidays = body.days;
      if (state.data && sections.app.isConnected) {
        if (follow) state.week = defaultWeek(old);
        render();
      }
      localStorage.setItem('usst-kb:holidays', JSON.stringify(body.days));
    }
  } catch { /* 离线或暂无校历文件时忽略 */ }
}

(async function boot() {
  if ('serviceWorker' in navigator) navigator.serviceWorker.register('sw.js').catch(() => {});
  // 刷新时弹层不会自己重新打开，把当前这条历史上弹层的记号去掉
  if (history.state?.layer) history.replaceState({ ...history.state, layer: undefined }, '');
  if (params.get('view') === 'week') state.view = 'week';
  loadMust();
  try { state.holidays = JSON.parse(localStorage.getItem('usst-kb:holidays')) || {}; } catch {}
  void loadCalendar();
  if (state.demo) {
    try {
      const r = await fetch('api/demo');
      if (r.ok) {
        Object.assign(state, { data: await r.json(), savedAt: Date.now() });
        return showApp();
      }
    } catch {}
  }
  load();
  if (state.data) {
    if (location.hash === '#login') history.replaceState(null, '', location.pathname + location.search);
    showApp();
  }
  else if (location.hash === '#login') showLogin();
  else showLanding();
})();
