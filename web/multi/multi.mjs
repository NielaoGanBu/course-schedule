// 课表 多校测试版（网页）。纯前端：不调用本站任何接口，课表和诊断只存在这台设备的 localStorage 里，
// 键名都以 kb-multi: 开头，和上理课表正式网页（usst-kb:）分开。
import {
  SCHOOLS, SYSTEM_LABEL, schoolById, ParseError, readPayload, parsePayload, termLabel,
  guessWeek, applyWeek, weekOf, maxWeek, redactText, redactUrl,
} from './parsers.mjs';

import { parseLocal, MAX_FILE_BYTES } from './local.mjs';

const VERSION = 'web-multi-2';
const K_SCHOOL = 'kb-multi:school';
const K_CUSTOM = 'kb-multi:custom-url';
const K_DATA = 'kb-multi:schedule';
const K_DIAG = 'kb-multi:diag';
const MAX_EVENTS = 300;
const DAYS = ['', '周一', '周二', '周三', '周四', '周五', '周六', '周日'];

const $ = (id) => document.getElementById(id);
const store = {
  get(k) { try { return localStorage.getItem(k); } catch { return null; } },
  set(k, v) { try { localStorage.setItem(k, v); return true; } catch { return false; } },
  del(k) { try { localStorage.removeItem(k); } catch {} },
  json(k) { try { return JSON.parse(localStorage.getItem(k)); } catch { return null; } },
};

// ---------------------------------------------------------------- 诊断

const LEVEL = { INFO: '信息', OK: '成功', WARN: '注意', FAIL: '失败' };

function record(level, step, message, details = {}) {
  const events = store.json(K_DIAG) || [];
  const safe = {};
  for (const [k, v] of Object.entries(details)) safe[redactText(k, 40)] = redactText(v, 200);
  events.push({ at: new Date().toISOString(), level, step: redactText(step, 60), message: redactText(message, 300), details: safe });
  store.set(K_DIAG, JSON.stringify(events.slice(-MAX_EVENTS)));
  renderDiag();
}
const diag = {
  info: (s, m, d) => record('INFO', s, m, d), ok: (s, m, d) => record('OK', s, m, d),
  warn: (s, m, d) => record('WARN', s, m, d), fail: (s, m, d) => record('FAIL', s, m, d),
};

function browserLine() {
  const ua = navigator.userAgent;
  const os = (/iPhone OS [\d_]+|iPad; CPU OS [\d_]+|Android [\d.]+|Mac OS X [\d_]+|Windows NT [\d.]+/.exec(ua) || ['未知系统'])[0].replace(/_/g, '.');
  const br = (/Version\/[\d.]+.*Safari|CriOS\/[\d.]+|FxiOS\/[\d.]+|EdgA?\/[\d.]+|Chrome\/[\d.]+|Firefox\/[\d.]+/.exec(ua) || ['未知浏览器'])[0].replace(/ Mobile\/\w+/, '');
  return `${os} · ${br}`;
}

function report() {
  const school = currentSchool();
  const saved = store.json(K_DATA);
  const lines = [
    '课表 多校测试版（网页）诊断报告',
    `生成时间：${new Date().toLocaleString('zh-CN', { hour12: false })}`,
    `页面版本：${VERSION}`,
    `浏览器：${browserLine()}`,
    `所选学校：${school.name}（${SYSTEM_LABEL[school.sys]}）`,
    saved && saved.data
      ? `本机课表：${schoolById(saved.schoolId)?.name || saved.schoolId}，${termLabel({ year: Number(saved.data.term.xnm), index: { 3: 1, 12: 2, 16: 3 }[saved.data.term.xqm] || 1 })}，${saved.data.courses.length} 门次课`
      : '本机课表：没有',
    '',
    '—— 步骤记录（旧 → 新）——',
  ];
  for (const e of store.json(K_DIAG) || []) {
    const t = new Date(e.at).toLocaleString('zh-CN', { hour12: false, month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' });
    const d = Object.entries(e.details || {}).map(([k, v]) => `${k}=${v}`).join('；');
    lines.push(`${t} [${LEVEL[e.level] || e.level}] ${e.step}：${e.message}${d ? `（${d}）` : ''}`);
  }
  // 整份再脱敏一遍，双保险
  return lines.map((l) => redactText(l, 600)).join('\n');
}

function renderDiag() {
  const list = $('diag-list');
  if (!list) return;
  const events = (store.json(K_DIAG) || []).slice(-60).reverse();
  list.replaceChildren(...(events.length ? events.map((e) => {
    const li = document.createElement('li');
    li.className = e.level;
    li.textContent = `[${LEVEL[e.level] || e.level}] ${e.step}：${e.message}`;
    return li;
  }) : [Object.assign(document.createElement('li'), { textContent: '还没有记录。选学校、读取课表后，这里会出现每一步的情况。' })]));
}

async function copyText(text, box, hint) {
  try {
    await navigator.clipboard.writeText(text);
    hint.textContent = '已复制。';
  } catch {
    box.hidden = false;
    box.value = text;
    box.focus();
    box.select();
    let ok = false;
    try { ok = document.execCommand('copy'); } catch {}
    hint.textContent = ok ? '已复制。' : '浏览器不让自动复制，请长按下面的文字全选后复制。';
  }
  hint.hidden = false;
}

// ---------------------------------------------------------------- 学校与书签

function currentSchool() { return schoolById(store.get(K_SCHOOL)) || SCHOOLS.find((s) => s.sys !== "local"); }

function fillSchools() {
  const sel = $('school');
  for (const s of SCHOOLS) {
    const o = document.createElement('option');
    o.value = s.id;
    o.textContent = `${s.name}（${s.level}）`;
    sel.append(o);
  }
  sel.value = currentSchool().id;
  sel.addEventListener('change', () => {
    store.set(K_SCHOOL, sel.value);
    diag.info('选学校', currentSchool().name, { 系统: SYSTEM_LABEL[currentSchool().sys] });
    showSchool();
  });
  $('custom-url').value = store.get(K_CUSTOM) || '';
  $('custom-url').addEventListener('input', () => {
    const input = $('custom-url').value.trim();
    // 自填入口只记住公开地址，查询参数、片段和内嵌用户信息不落盘。
    const url = normalizeUrl(input);
    const parsed = url && new URL(url);
    store.set(K_CUSTOM, parsed && !parsed.username && !parsed.password ? parsed.origin + parsed.pathname : '');
    showSchool();
  });
}

function normalizeUrl(input) {
  let s = String(input || '').trim();
  if (!s || /\s/.test(s)) return null;
  if (!/^https?:\/\//i.test(s)) s = `https://${s}`;
  try { const u = new URL(s); return /^https?:$/.test(u.protocol) ? u.href : null; } catch { return null; }
}

function showSchool() {
  const s = currentSchool();
  $('school-note').textContent = `${SYSTEM_LABEL[s.sys]} · ${s.level}`;
  $('how').textContent = s.how + (s.sys === 'zhengfang' ? ' 若默认学期还没有排课，可在书签浮层切换学年和学期，点「重新读取」。' : '');
  $('bookmark-steps').hidden = s.sys === 'local';
  if (s.sys === 'local') $('local-import').open = true;
  $('local-error').hidden = true;
  $('custom-row').hidden = !s.custom;
  const link = $('open-school');
  let url = s.custom ? normalizeUrl($('custom-url').value) : s.entry;
  if (s.sys === 'urp' && url) {
    const u = new URL(url);
    if (u.protocol !== 'https:' || u.username || u.password) url = null;
  }
  if (url) { link.href = url; link.removeAttribute('aria-disabled'); link.hidden = false; } else { link.removeAttribute('href'); link.hidden = s.custom; }
}

let bookmarklet = '';

async function buildBookmarklet() {
  const res = await fetch('grab.js', { cache: 'no-cache' });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  const src = await res.text();
  const page = location.origin + location.pathname;
  const code = src.split('\n').map((l) => l.trim()).filter((l) => l && !l.startsWith('//')).join('\n')
    .replace('__KB_MULTI_PAGE__', page);
  bookmarklet = `javascript:${code.replace(/%/g, '%25').replace(/\n/g, '%0A').replace(/#/g, '%23').replace(/ /g, '%20').replace(/"/g, '%22').replace(/</g, '%3C').replace(/>/g, '%3E')}`;
  $('bookmarklet').href = bookmarklet;
}

// ---------------------------------------------------------------- 导入

let pending = null; // { school, result, week, hadCalendar }

function schoolFor(payload) {
  const chosen = currentSchool();
  if (payload.sys === chosen.sys) return chosen;
  const fallback = SCHOOLS.find((s) => s.sys === payload.sys && s.custom) || SCHOOLS.find((s) => s.sys === payload.sys) || chosen;
  diag.warn('认学校', `所选学校是${SYSTEM_LABEL[chosen.sys]}，书签认出的是${SYSTEM_LABEL[payload.sys] || '未知系统'}，按后者处理`);
  return fallback;
}

function importText(text, via) {
  const err = $('import-error');
  err.hidden = true;
  diag.info('导入', `开始（${via}）`, { 长度: String(text.length) });
  let payload;
  try {
    payload = readPayload(text);
  } catch (e) {
    const p = (() => { try { return JSON.parse(text.slice(text.indexOf('{'), text.lastIndexOf('}') + 1)); } catch { return null; } })();
    if (p && Array.isArray(p.steps)) logSteps(p);
    fail(e);
    return;
  }
  logSteps(payload);
  const school = schoolFor(payload);
  try {
    const result = parsePayload(school, payload, new Date());
    diag.ok('解析课表', `识别到 ${result.data.courses.length} 门次课程`, { ...Object.fromEntries(Object.entries(result.stats).map(([k, v]) => [k, String(v)])), 学期: `${result.data.term.xnm}/${result.data.term.xqm}` });
    for (const w of result.warnings) diag.warn('解析课表', w);
    showConfirm(school, result);
  } catch (e) {
    fail(e);
  }
}

function logSteps(p) {
  diag.info('书签', `在学校页面运行（${SYSTEM_LABEL[p.sys] || '没认出系统'}）`, {
    页面: redactUrl(p.page), 框架: String(p.frames ?? ''), 跨域无法读取: String(p.blocked ?? ''),
  });
  for (const s of p.steps || []) (s.ok ? diag.ok : diag.warn)(`书签 · ${s.step}`, s.info || (s.ok ? '成功' : '没成功'));
  if (p.error) diag.fail('书签', p.error);
}

function fail(e) {
  const known = e instanceof ParseError;
  const msg = known ? e.message : `导入失败：${e && e.message}`;
  (known ? diag.warn : diag.fail)('导入', msg, known ? { 代码: e.code } : {});
  const err = $('import-error');
  err.textContent = `${msg}\n如果一直不行，请在下面复制诊断报告发给开发者。`;
  err.hidden = false;
  show('setup');
}

function show(view) {
  $('view-setup').hidden = view !== 'setup';
  $('view-confirm').hidden = view !== 'confirm';
  $('view-schedule').hidden = view !== 'schedule';
  window.scrollTo(0, 0);
}

function showConfirm(school, result) {
  const data = result.data;
  const hadCalendar = !!data.calendar;
  const week = guessWeek(data, new Date());
  pending = { school, result, week, guessed: week, hadCalendar };
  const term = { year: Number(data.term.xnm), index: { 3: 1, 12: 2, 16: 3 }[data.term.xqm] || 1 };
  $('confirm-sum').textContent = `${school.name} · ${termLabel(term)} · ${data.courses.length} 门次课${data.periodSource === 'school' ? ' · 有上课时间' : ' · 作息待确认，缺失节次按估算时间显示'}`;
  $('confirm-warn').replaceChildren(...result.warnings.map((w) => Object.assign(document.createElement('li'), { textContent: w })));
  $('week-note').textContent = hadCalendar ? '学校给了开学日期，周数是算出来的；不对的话可以改。' : '学校没给开学日期，请把周数调成今天实际是第几周。';
  renderWeek();
  const box = $('confirm-list');
  box.replaceChildren(...data.courses.slice(0, 60).map((c) => item(c, data.periods)));
  if (data.courses.length > 60) box.append(Object.assign(document.createElement('p'), { className: 'note', textContent: `还有 ${data.courses.length - 60} 门次没列出。` }));
  show('confirm');
}

function renderWeek() { $('week-now').textContent = String(pending.week); }

function save() {
  let data = pending.result.data;
  const today = new Date();
  // 学校给了开学日期、同学也没改周数，就保留学校的日期；否则按「今天是第几周」倒推
  if (!pending.hadCalendar || pending.week !== pending.guessed) data = applyWeek(data, today, pending.week);
  if (!data.courses.length) return fail(new Error('课表为空，已保留原课表。'));
  const ok = store.set(K_DATA, JSON.stringify({ schoolId: pending.school.id, data, savedAt: new Date().toISOString() }));
  if (!ok) { diag.fail('保存', '浏览器不让保存（可能是无痕模式或存储已满）'); fail(new Error('浏览器不让保存课表，请关掉无痕浏览后再试。')); return; }
  diag.ok('保存', `已保存到这台设备，今天是第 ${pending.week} 周`);
  pending = null;
  $('paste').value = '';
  showSchedule();
}

// ---------------------------------------------------------------- 课表

let viewWeek = 1;

function periodOf(periods, n) {
  const hour = String(Math.min(23, n + 7)).padStart(2, '0');
  return periods?.find((p) => p.n === n && p.start < p.end) || { start: hour + ':00', end: hour + ':45' };
}

function item(c, periods, withDay = true) {
  const row = document.createElement('div');
  row.className = 'item';
  const time = document.createElement('div');
  time.className = 'time';
  time.textContent = `${withDay ? `${DAYS[c.day]} ` : ''}${c.startTime || periodOf(periods, c.startSection).start}–${c.endTime || periodOf(periods, c.endSection).end}`;
  const main = document.createElement('div');
  main.className = 'main';
  const name = document.createElement('b');
  name.textContent = c.name;
  const meta = document.createElement('span');
  meta.className = 'meta';
  meta.textContent = [c.room, c.campus, c.teacher, c.note].filter(Boolean).join(' · ') || '—';
  const sub = document.createElement('span');
  sub.className = 'meta';
  sub.textContent = `第 ${c.startSection}${c.endSection > c.startSection ? `-${c.endSection}` : ''} 节 · ${c.weeksText || ''}`;
  main.append(name, meta, sub);
  row.append(time, main);
  return row;
}

function showSchedule() {
  const saved = store.json(K_DATA);
  if (!saved || !saved.data) { show('setup'); return; }
  const { data } = saved;
  const school = schoolById(saved.schoolId);
  const term = { year: Number(data.term.xnm), index: { 3: 1, 12: 2, 16: 3 }[data.term.xqm] || 1 };
  $('sch-title').textContent = `${school ? school.name : '我的'}课表`;
  $('sch-sub').textContent = (data.periodSource === 'unconfirmed' || !data.periods ? '作息待确认 · ' : '') + `${termLabel(term)} · ${data.courses.length} 门次课 · ${new Date(saved.savedAt).toLocaleDateString('zh-CN')} 导入`;
  viewWeek = currentWeek(data);
  renderSchedule();
  show('schedule');
}

function currentWeek(data) {
  const w = data.calendar ? weekOf(data.calendar.start, new Date()) : 1;
  return Math.min(Math.max(w, 1), maxWeek(data));
}

function renderSchedule() {
  const { data } = store.json(K_DATA);
  const max = maxWeek(data);
  const now = currentWeek(data);
  $('week-label').textContent = `第 ${viewWeek} 周${viewWeek === now ? '（本周）' : ''}`;
  $('prev').disabled = viewWeek <= 1;
  $('next').disabled = viewWeek >= max;
  const list = $('list');
  const days = [];
  for (let d = 1; d <= 7; d++) {
    const cs = data.courses.filter((c) => c.day === d && c.weeks.includes(viewWeek)).sort((a, b) => a.startSection - b.startSection);
    if (!cs.length) continue;
    const box = document.createElement('div');
    box.className = 'day';
    const h = document.createElement('h3');
    let label = DAYS[d];
    if (data.calendar) {
      const date = new Date(`${data.calendar.start}T00:00:00`);
      date.setDate(date.getDate() + (viewWeek - 1) * 7 + d - 1);
      label += ` · ${date.getMonth() + 1} 月 ${date.getDate()} 日`;
    }
    h.textContent = label;
    box.append(h, ...cs.map((c) => item(c, data.periods, false)));
    days.push(box);
  }
  list.replaceChildren(...(days.length ? days : [Object.assign(document.createElement('p'), { className: 'empty', textContent: '这一周没有课。' })]));
  const extra = (data.extra || []).filter(Boolean);
  if (extra.length) list.append(Object.assign(document.createElement('p'), { className: 'note', textContent: `不排时间的课：${extra.join('；')}` }));
}

// ---------------------------------------------------------------- 启动

// 文件只作文本读取，不加载来源页，也不把文件名、原文或异常写进诊断。
async function previewLocal(file) {
  const school = currentSchool();
  const error = $('local-error');
  error.hidden = true;
  $('school').disabled = $('local-file').disabled = $('local-preview').disabled = true;
  try {
    if (file && file.size > MAX_FILE_BYTES) throw new ParseError('文件过大，请选择 2 MB 以内的文件。', 'SIZE');
    const input = file ? new TextDecoder('utf-8', { fatal: true }).decode(await file.arrayBuffer()) : $('local-csv').value;
    const result = parseLocal(school, input);
    showConfirm(school, result);
    $('local-csv').value = '';
  } catch (e) {
    error.textContent = e instanceof ParseError ? e.message : '无法解析课表，请检查文件是否为 UTF-8 编码。';
    error.hidden = false;
  } finally {
    $('local-file').value = '';
    $('school').disabled = $('local-file').disabled = $('local-preview').disabled = false;
  }
}

function wire() {
  $('local-file').addEventListener('change', (event) => {
    const file = event.target.files[0];
    if (file) return previewLocal(file);
  });
  $('local-preview').addEventListener('click', () => previewLocal(null));
  $('copy-bm').addEventListener('click', async () => {
    const hint = $('bm-hint');
    if (!bookmarklet) { hint.textContent = '书签代码还没准备好，请刷新页面再试。'; hint.hidden = false; return; }
    await copyText(bookmarklet, $('bm-box'), hint);
    diag.info('书签', '复制了书签代码', { 长度: String(bookmarklet.length) });
  });
  $('bookmarklet').addEventListener('click', (e) => {
    e.preventDefault();
    const hint = $('bm-hint');
    hint.textContent = '这个按钮要拖到书签栏，或者按「复制书签代码」新建书签；在这个页面上点它没有用，要到学校的课表页面上点书签。';
    hint.hidden = false;
  });
  $('import').addEventListener('click', () => {
    const text = $('paste').value;
    if (!text.trim()) { fail(new ParseError('还没有粘贴内容。请先在学校页面点书签，按「复制」，再粘贴到这里。', 'EMPTY_PASTE')); return; }
    importText(text, '粘贴');
  });
  $('paste-btn').addEventListener('click', async () => {
    try {
      const t = await navigator.clipboard.readText();
      $('paste').value = t;
      if (t.trim()) importText(t, '剪贴板');
    } catch {
      $('paste').focus();
      const err = $('import-error');
      err.textContent = '浏览器不让直接读剪贴板，请长按上面的输入框，选「粘贴」。';
      err.hidden = false;
    }
  });
  $('week-minus').addEventListener('click', () => { pending.week = Math.max(1, pending.week - 1); renderWeek(); });
  $('week-plus').addEventListener('click', () => { pending.week = Math.min(30, pending.week + 1); renderWeek(); });
  $('save').addEventListener('click', save);
  $('back').addEventListener('click', () => { pending = null; show(store.json(K_DATA) ? 'schedule' : 'setup'); });
  $('prev').addEventListener('click', () => { viewWeek--; renderSchedule(); });
  $('next').addEventListener('click', () => { viewWeek++; renderSchedule(); });
  $('this-week').addEventListener('click', () => { viewWeek = currentWeek(store.json(K_DATA).data); renderSchedule(); });
  $('reimport').addEventListener('click', () => show('setup'));
  $('clear').addEventListener('click', () => {
    if (!window.confirm('清除这台设备上导入的课表？诊断记录会保留。')) return;
    store.del(K_DATA);
    diag.info('清除课表', '已清除这台设备上的课表');
    show('setup');
  });
  $('copy-report').addEventListener('click', async () => {
    await copyText(report(), $('report-box'), $('report-hint'));
  });
  $('clear-diag').addEventListener('click', () => { store.del(K_DIAG); renderDiag(); });
}

function start() {
  fillSchools();
  showSchool();
  wire();
  renderDiag();
  buildBookmarklet().catch((e) => diag.fail('书签', `书签代码没准备好：${e.message}`));
  const hash = location.hash;
  if (hash.startsWith('#import=')) {
    // 数据只在网址 # 后面（不会发给服务器），读完马上从地址栏和历史里去掉
    history.replaceState(null, '', location.pathname);
    let text = '';
    try { text = decodeURIComponent(hash.slice(8)); } catch { text = ''; }
    if (text) { importText(text, '书签直接打开'); return; }
  }
  if (store.json(K_DATA)) showSchedule(); else show('setup');
}

start();
