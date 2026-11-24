// 上理课表前端：无构建、无依赖。数据来自 POST /api/schedule，保存在本机 localStorage。
'use strict';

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
const state = { data: null, username: '', savedAt: null, view: 'today', week: null, demo: params.has('demo') };

// ---------- 时间 ----------
function now() {
  const o = params.get('now'); // 调试：?now=2026-11-23T10:05
  const d = o ? new Date(o) : new Date();
  return isNaN(d) ? new Date() : d;
}
const toMin = (hhmm) => { const [h, m] = hhmm.split(':').map(Number); return h * 60 + m; };
const minOfDay = (d) => d.getHours() * 60 + d.getMinutes();
const isoDay = (d) => (d.getDay() + 6) % 7 + 1; // 1 = 周一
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
const timeOf = (c) => ({ start: period(c.startSection).start, end: period(c.endSection).end });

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

function statusAt(c, date) {
  const t = timeOf(c), m = minOfDay(date);
  if (m >= toMin(t.end)) return 'done';
  if (m >= toMin(t.start)) return 'live';
  return 'upcoming';
}

/** 从现在往后找下一节课（最多看到学期结束） */
function findNext(from) {
  const w0 = weekOf(from);
  if (w0 == null) return null;
  for (let i = 0; i < 7 * 30; i++) {
    const d = new Date(from.getFullYear(), from.getMonth(), from.getDate() + i);
    const w = weekOf(d);
    if (w > maxWeek()) return null;
    if (w < 1) continue;
    for (const c of coursesOn(w, isoDay(d))) {
      if (i > 0 || statusAt(c, from) === 'upcoming') return { course: c, date: d, offset: i };
    }
  }
  return null;
}

// ---------- 存储 ----------
function load() {
  try {
    const v = JSON.parse(localStorage.getItem(STORE_KEY) || 'null');
    if (v && v.data && Array.isArray(v.data.courses)) Object.assign(state, { data: v.data, username: v.username || '', savedAt: v.savedAt });
  } catch { /* 隐私模式等情况下读不到，就当没登录 */ }
}
function save() {
  try {
    localStorage.setItem(STORE_KEY, JSON.stringify({ data: state.data, username: state.username, savedAt: state.savedAt }));
  } catch { /* 存不下也不影响这次显示 */ }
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
  playLandingArt();
  scrollTo({ top: 0 });
  document.title = '上理课表';
  maybeShowInstall();
}

/** canCancel：已有课表时从“更新课表”进来，返回到课表；否则返回首页 */
function showLogin({ canCancel = false } = {}) {
  mount('login');
  hideBar();
  hideInstall();
  const updating = canCancel && state.data;
  $('login-title').textContent = updating ? '更新课表' : '登录';
  $('login-sub').textContent = updating
    ? `${state.savedAt ? `现在的课表更新于 ${md(new Date(state.savedAt))} ${hm(new Date(state.savedAt))}。` : ''}更新失败不会影响已保存的课表。`
    : '上海理工大学统一身份认证';
  $('submit').textContent = updating ? '登录并更新' : '登录并读取课表';
  $('cancel').textContent = updating ? '返回课表' : '返回首页';
  $('cancel').onclick = updating ? showApp : () => (history.state?.login ? history.back() : showLanding());
  $('form-error').hidden = true;
  $('username').value = state.username || '';
  $('password').value = '';
  (state.username ? $('password') : $('username')).focus({ preventScroll: true });
  scrollTo({ top: 0 });
  document.title = updating ? '更新课表 · 上理课表' : '登录 · 上理课表';
}

function showApp() {
  mount('app');
  document.querySelector('.tabs').hidden = false;
  document.querySelector('.bar-end').hidden = false;
  const t = now();
  if (state.week == null) state.week = defaultWeek(t);
  render();
  document.title = '上理课表';
  maybeShowInstall();
}

const clampWeek = (w) => Math.min(Math.max(w, 1), maxWeek());
const hasWeekend = () => state.data.courses.some((c) => c.day >= 6);
/** 周六周日打开时，没有周末课就直接看下周 */
function defaultWeek(t) {
  const w = weekOf(t) ?? 1;
  return clampWeek(isoDay(t) >= 6 && !hasWeekend() ? w + 1 : w);
}

function setView(v) {
  state.view = v;
  $('app').dataset.view = v;
  for (const b of document.querySelectorAll('.tabs button')) b.setAttribute('aria-selected', String(b.dataset.view === v));
  if (v === 'week') placeNowLine();
}

// ---------- 渲染：今天 ----------
function renderToday() {
  const t = now();
  const w = weekOf(t);
  const d = isoDay(t);
  $('today-title').textContent = `${md(t)} ${DAY_NAMES[d]}`;

  const list = w != null && w >= 1 && w <= maxWeek() ? coursesOn(w, d) : [];
  let sub;
  if (w == null) sub = '没读到开学日期，周次按第 1 周显示';
  else if (w < 1) sub = `还有 ${Math.ceil((termMonday() - startOfDay(t)) / DAY_MS)} 天开学`;
  else if (w > maxWeek()) sub = `第 ${w} 周 · 这学期的课已经结束`;
  else if (!list.length) sub = `第 ${w} 周 · 今天没有课`;
  else sub = `第 ${w} 周 · 今天 ${list.length} 门课，${timeOf(list[list.length - 1]).end} 下课`;
  $('today-sub').textContent = sub;

  // 现在 / 下一节：有课时整张卡片是打开详情的按钮，节次尺放在卡片底部
  const live = list.find((c) => statusAt(c, t) === 'live');
  const next = live ? null : findNext(t);
  const focus = live || next?.course;
  const box = el(focus ? 'button' : 'div', 'now');
  if (!focus) {
    box.append(el('span', 'now-empty', w != null && w > maxWeek() ? '这学期没有更多课了。' : '后面没有排课。'));
  } else {
    const tm = timeOf(focus);
    let label, cls = 'now-state';
    if (live) label = `正在上课 · 还有 ${fmtDur(toMin(tm.end) - minOfDay(t))}下课`;
    else if (next.offset === 0) label = `下一节 · ${fmtDur(toMin(tm.start) - minOfDay(t))}后上课`;
    else {
      cls += ' quiet';
      const when = next.offset === 1 ? '明天' : next.offset === 2 ? '后天' : `${md(next.date)}`;
      label = `${list.length ? '今天的课上完了' : '今天没有课'} · 下一节在${when}（${DAY_NAMES[isoDay(next.date)]}）`;
    }
    box.type = 'button';
    box.setAttribute('aria-label', `${label}，${focus.name}，${focus.room || '未排地点'}，打开课程详情`);
    box.append(
      el('span', cls, label),
      el('span', 'now-name', focus.name),
      el('span', 'now-room', focus.room || '未排地点'),
      el('span', 'now-meta', `${tm.start}–${tm.end} · 第 ${focus.startSection}–${focus.endSection} 节${focus.teacher ? ' · ' + shortTeachers(focus.teacher) : ''}`),
    );
    box.onclick = () => openDetail(focus);
  }
  box.append(renderRuler(list, t));
  $('now').replaceChildren(box);

  const ol = $('day-list');
  ol.replaceChildren();
  if (!list.length) {
    const li = el('li', 'day-empty', '今天没有课。');
    ol.append(li);
  }
  for (const c of list) ol.append(dayRow(c, statusAt(c, t)));

  // 下一个上课日（明天、或者周五时的下周一）
  const later = $('later-list');
  later.replaceChildren();
  for (let i = 1; i <= 14; i++) {
    const d2 = new Date(t.getFullYear(), t.getMonth(), t.getDate() + i);
    const w2 = weekOf(d2);
    if (w2 == null || w2 > maxWeek()) break;
    const l2 = w2 >= 1 ? coursesOn(w2, isoDay(d2)) : [];
    if (!l2.length) continue;
    const when = i === 1 ? '明天' : i === 2 ? '后天' : md(d2);
    $('later-title').textContent = `${when} · ${DAY_NAMES[isoDay(d2)]} · ${l2.length} 门课`;
    for (const c of l2) later.append(dayRow(c, 'upcoming'));
    break;
  }
  $('later-block').hidden = !later.children.length;
  $('day-title').textContent = list.length ? `今天 · ${list.length} 门课` : '今天';
}

function dayRow(c, st) {
  const tm = timeOf(c);
  const li = el('li');
  const b = el('button', `day-row ${st}`);
  b.type = 'button';
  const time = el('span', 'day-time', `${tm.start}–${tm.end}`);
  time.append(el('small', null, `第 ${c.startSection}–${c.endSection} 节`));
  const info = el('span');
  info.append(el('span', 'day-name', c.name), el('span', 'day-where', [c.room, shortTeachers(c.teacher)].filter(Boolean).join(' · ')));
  b.append(time, info);
  b.onclick = () => openDetail(c);
  li.append(b);
  return li;
}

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
  if (m >= t0 && m <= t1) {
    const nowMark = el('span', 'ruler-now');
    nowMark.style.left = pct(m) + '%';
    track.append(nowMark);
  }
  const labels = el('span', 'ruler-labels');
  // 只标上午、下午、晚上三段的起点；放学时间副标题里已经写了
  const marks = [ps[0].start, ps.find((p) => p.n === 6)?.start, ps.find((p) => p.n === 11)?.start].filter(Boolean);
  for (const s of marks) {
    const sp = el('span', null, s);
    sp.style.left = pct(toMin(s)) + '%';
    labels.append(sp);
  }
  const ruler = el('span', 'ruler');
  ruler.setAttribute('aria-hidden', 'true');
  ruler.append(track, labels);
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

const shortTeachers = (s) => {
  const list = (s || '').split(/[,，、]/).filter(Boolean);
  return list.length > 2 ? `${list[0]}等 ${list.length} 位老师` : list.join('、');
};

// ---------- 渲染：周 ----------
function renderWeek() {
  const t = now();
  const w = state.week;
  const curW = weekOf(t);
  const showWeekend = hasWeekend();
  const days = showWeekend ? 7 : 5;

  $('week-title').textContent = `第 ${w} 周${w === curW ? '（本周）' : w === curW + 1 ? '（下周）' : ''}`;
  const d1 = dateOf(w, 1), dN = dateOf(w, days);
  const weekCourses = state.data.courses.filter((c) => c.weeks.includes(w) && c.day <= days);
  $('week-range').textContent = `${d1 ? `${md(d1)} – ${md(dN)} · ` : ''}${weekCourses.length} 次课`;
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
  g.replaceChildren();
  g.style.setProperty('--days', days);
  g.style.gridTemplateRows = rows.join(' ');
  const todayCol = w === curW && isoDay(t) <= days ? isoDay(t) : null;

  const corner = el('div', 'g-corner');
  corner.style.gridArea = '1 / 1';
  g.append(corner);
  for (let d = 1; d <= days; d++) {
    const h = el('div', `g-head${d === todayCol ? ' is-today' : ''}`);
    h.style.gridArea = `1 / ${d + 1}`;
    h.dataset.day = d;
    const date = dateOf(w, d);
    h.append(el('b', null, date ? String(date.getDate()) : DAY_NAMES[d].slice(1)), document.createTextNode(DAY_NAMES[d]));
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
    const list = coursesOn(w, d);
    // 同一时段有两门课（冲突）时并排显示
    const lanes = [];
    for (const c of list) {
      let lane = lanes.findIndex((end) => end < c.startSection);
      if (lane < 0) { lane = lanes.length; lanes.push(0); }
      lanes[lane] = c.endSection;
      c._lane = lane;
    }
    for (const c of list) {
      const overlap = list.filter((o) => o.startSection <= c.endSection && o.endSection >= c.startSection);
      const n = Math.max(...overlap.map((o) => o._lane)) + 1;
      const b = el('button', 'block');
      b.type = 'button';
      b.style.gridArea = `${rowOf[c.startSection]} / ${d + 1} / ${rowOf[c.endSection] + 1} / ${d + 2}`;
      if (n > 1) {
        b.style.width = `calc(${100 / n}% - 4px)`;
        b.style.marginLeft = `calc(${(100 * c._lane) / n}% + 2px)`;
        b.style.justifySelf = 'start';
      }
      if (d === todayCol) {
        const st = statusAt(c, t);
        if (st !== 'upcoming') b.classList.add(st);
      } else if (curW != null && (w < curW || (w === curW && d < isoDay(t)))) {
        b.classList.add('done');
      }
      const nick = nickname(c.name);
      b.append(nameNode(`block-name${nick ? ' has-nick' : ''}`, c.name));
      if (nick) b.append(el('span', 'block-nick', nick));
      b.append(roomNode(c.room));
      b.setAttribute('aria-label', `${DAY_NAMES[d]} 第 ${c.startSection}–${c.endSection} 节 ${c.name} ${c.room}`);
      b.onclick = () => openDetail(c);
      g.append(b);
    }
  }
  // 下一节课描边
  const nx = findNext(t);
  if (nx && weekOf(nx.date) === w && nx.offset === 0) {
    const i = coursesOn(w, isoDay(nx.date)).indexOf(nx.course);
    const blocks = [...g.querySelectorAll('.block')].filter((b) => b.style.gridArea.split(' / ')[1] === String(isoDay(nx.date) + 1));
    blocks[i]?.classList.add('next');
  }

  // 本周不上的课
  const absent = [...new Map(state.data.courses.filter((c) => !c.weeks.includes(w)).map((c) => [c.name, c])).values()];
  $('week-note').textContent = absent.length
    ? `本周不上：${absent.map((c) => `${c.name}（${fmtWeeks(c.weeksText)}）`).join('、')}`
    : '';
  if (state.data.extra?.length) $('week-note').textContent += `${absent.length ? '。' : ''}没有固定时间：${state.data.extra.join('、')}`;

  requestAnimationFrame(placeNowLine);
}

/** 今天这一列上画一条“现在”线 */
function placeNowLine() {
  const g = $('grid');
  if (!g) return; // 登录页上课表不在文档里
  g.querySelector('.grid-now')?.remove();
  const head = g.querySelector('.g-head.is-today');
  if (!head || !g.offsetParent) return;
  // 正在上课时课程块已经整块变蓝，不再叠一条同色的线；只在课间画
  if (g.querySelector('.block.live')) return;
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
  setView(state.view);
  const stamp = state.savedAt ? `更新于 ${md(new Date(state.savedAt))} ${hm(new Date(state.savedAt))}` : '';
  $('stamp').textContent = stamp;
  $('stamp-line').textContent = stamp ? `课表${stamp}` : '';
}

// ---------- 详情 ----------
function openDetail(c) {
  const tm = timeOf(c);
  $('d-name').textContent = c.name;
  const t = now();
  const w = weekOf(t);
  const today = w != null && c.day === isoDay(t) && c.weeks.includes(w);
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
  $('detail').showModal();
}
$('detail').addEventListener('click', (e) => { if (e.target === e.currentTarget) e.currentTarget.close(); });

// 首页的示意课表：滚到眼前时再让课程块飞入
function playLandingArt() {
  const art = $('landing-art');
  if (!art || !('IntersectionObserver' in window) || matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  art.classList.remove('is-in');
  art.classList.add('is-pending');
  const play = () => {
    io.disconnect();
    clearTimeout(fallback);
    if (!art.classList.contains('is-pending')) return;
    art.classList.remove('is-pending');
    void art.offsetWidth;
    art.classList.add('is-in');
  };
  const io = new IntersectionObserver((entries) => { if (entries.some((e) => e.isIntersecting)) play(); }, { threshold: 0.2 });
  // 兜底：观察回调迟迟不来（页面在后台等情况）时也要把课表显示出来
  const fallback = setTimeout(play, 2000);
  io.observe(art);
}

// ---------- 登录 ----------
$('login-form').addEventListener('submit', async (e) => {
  e.preventDefault();
  const username = $('username').value.trim();
  const password = $('password').value;
  const err = $('form-error');
  if (!username || !password) {
    err.textContent = '请填写学号和密码。';
    err.hidden = false;
    return;
  }
  const btn = $('submit');
  btn.disabled = true;
  btn.textContent = '正在登录学校系统…';
  err.hidden = true;
  try {
    const res = await fetch('api/schedule', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password }),
    });
    const body = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(body.message || `课表服务出错了（${res.status}）`);
    $('password').value = '';
    Object.assign(state, { data: body, username, savedAt: Date.now(), week: null });
    save();
    history.replaceState(null, '', location.pathname + location.search); // 去掉 #login
    showApp();
  } catch (ex) {
    err.textContent = ex instanceof TypeError ? '连不上课表服务器，请检查网络后再试。' : ex.message;
    err.hidden = false;
  } finally {
    btn.disabled = false;
    btn.textContent = $('login-title').textContent === '更新课表' ? '登录并更新' : '登录并读取课表';
  }
});

// 首页按钮进登录页时记一条历史，浏览器返回键回到首页
$('go-login').onclick = () => { history.pushState({ login: true }, '', '#login'); showLogin(); };
addEventListener('popstate', () => { if (!state.data) (location.hash === '#login' ? showLogin() : showLanding()); });
$('refresh').onclick = () => showLogin({ canCancel: true });
$('logout').onclick = () => {
  if (!confirm('退出后会删除这台设备上保存的课表，下次需要重新登录。')) return;
  try { localStorage.removeItem(STORE_KEY); } catch {}
  Object.assign(state, { data: null, savedAt: null, week: null });
  history.replaceState(null, '', location.pathname + location.search);
  showLanding();
};
for (const b of document.querySelectorAll('.tabs button')) b.onclick = () => { setView(b.dataset.view); scrollTo({ top: 0 }); };
$('prev').onclick = () => { state.week = clampWeek(state.week - 1); renderWeek(); };
$('next').onclick = () => { state.week = clampWeek(state.week + 1); renderWeek(); };
$('this-week').onclick = () => { state.week = defaultWeek(now()); renderWeek(); };

addEventListener('scroll', () => document.querySelector('.bar').classList.toggle('scrolled', scrollY > 4), { passive: true });
addEventListener('resize', () => requestAnimationFrame(placeNowLine));
// 停在页面上时每分钟刷新一次“现在”
setInterval(() => { if (state.data && sections.app.isConnected) render(); }, 60 * 1000);
document.addEventListener('visibilitychange', () => { if (!document.hidden && state.data && sections.app.isConnected) render(); });

// ---------- 装到手机桌面 ----------
// Android 的 Edge / Chrome 会给 beforeinstallprompt，点“安装”直接弹系统安装框；
// iPhone 的 Safari 没有这个接口，只能教用户点“分享 → 添加到主屏幕”；微信、QQ 内置浏览器要先换到浏览器里。
const INSTALL_KEY = 'usst-kb:install-dismissed';
const ua = navigator.userAgent;
const isIOS = /iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1);
const isInApp = /MicroMessenger|\bQQ\/|DingTalk|Weibo/i.test(ua);
const isMobile = isIOS || /Android/i.test(ua);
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
  if (!isMobile || isStandalone() || installDismissed()) return hideInstall();
  if (!sections.landing.isConnected && !sections.app.isConnected) return hideInstall();
  $('install-sub').textContent = isInApp ? '先在浏览器里打开，再装到桌面' : '像 App 一样打开，没网也能看课表';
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

function installSteps() {
  if (isInApp) return {
    title: '先换到浏览器里打开',
    steps: [
      '点右上角的 <strong>···</strong>',
      `选 <strong>${isIOS ? '在 Safari 中打开' : '在浏览器中打开'}</strong>`,
      '在浏览器里再点一次底部的 <strong>安装</strong>',
    ],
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

$('install-go').onclick = async () => {
  if (installEvent) {
    const e = installEvent;
    installEvent = null;
    await e.prompt();
    const { outcome } = await e.userChoice;
    if (outcome === 'accepted') hideInstall();
    return;
  }
  const { title, steps } = installSteps();
  $('ig-title').textContent = title;
  $('ig-steps').innerHTML = steps.map((h) => `<li><span>${h}</span></li>`).join('');
  $('install-guide').showModal();
};
$('install-x').onclick = () => {
  try { localStorage.setItem(INSTALL_KEY, String(Date.now())); } catch {}
  hideInstall();
};
$('install-guide').addEventListener('click', (e) => { if (e.target === e.currentTarget) e.currentTarget.close(); });

// ---------- 启动 ----------
(async function boot() {
  if ('serviceWorker' in navigator) navigator.serviceWorker.register('sw.js').catch(() => {});
  if (params.get('view') === 'week') state.view = 'week';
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
  if (state.data) showApp();
  else if (location.hash === '#login') showLogin();
  else showLanding();
})();
