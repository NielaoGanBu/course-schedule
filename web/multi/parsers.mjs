// 多校测试网页：把书签从学校页面里读到的数据（payload）整理成和 /api/schedule 一样的课表格式。
// 和安卓多校测试版的 Kotlin 解析器（android/.../school/）是同一套规则，这里只用纯 JS，Node 测试可以直接跑。
// 不联网、不读 DOM。

// ---------------------------------------------------------------- 学校

import { schoolsForWeb } from './catalog.mjs';

const catalogUrl = new URL('./schools.json', import.meta.url);
const catalog = typeof window === 'undefined' && catalogUrl.protocol === 'file:'
  ? JSON.parse(await (await import('node:fs/promises')).readFile(catalogUrl, 'utf8'))
  : await (await fetch(catalogUrl)).json();
export const SCHOOLS = schoolsForWeb(catalog);

export const SYSTEM_LABEL = { local: 'CSV / HTML / JSON', urp: '新 URP 教务', zhengfang: '正方教务', eams: '树维教务', qiangzhi: '强智教务', timetableplus: 'e-Bridge 课表' };

export const schoolById = (id) => SCHOOLS.find((s) => s.id === id) || null;

export class ParseError extends Error {
  constructor(message, code) { super(message); this.code = code; }
}

// ---------------------------------------------------------------- 学期、文字

export function termLabel(t) { return `${t.year}-${t.year + 1} 学年第 ${t.index} 学期`; }
export function appCode(index) { return index === 2 ? '12' : index === 3 ? '16' : '3'; }

/** 8 月到次年 1 月算第一学期，2 到 7 月算第二学期 */
export function termByDate(date = new Date()) {
  const y = date.getFullYear();
  const m = date.getMonth() + 1;
  if (m >= 8) return { year: y, index: 1 };
  if (m === 1) return { year: y - 1, index: 1 };
  return { year: y - 1, index: 2 };
}

export function termIndexFromName(name) {
  const s = String(name || '').trim();
  if (/^[1一]$|第[1一]|秋|上学期/.test(s)) return 1;
  if (/^[2二]$|第[2二]|春|下学期/.test(s)) return 2;
  if (/^[3三]$|第[3三]|夏|小学期|短学期/.test(s)) return 3;
  return null;
}

/** "1-8周,10-16周(双)" → [1..8, 10,12,14,16] */
export function parseWeeks(text) {
  if (!text || !String(text).trim()) return [];
  const weeks = new Set();
  for (const raw of String(text).split(/[,，、;；]/)) {
    const part = raw.trim();
    if (!part) continue;
    const odd = part.includes('单');
    const even = part.includes('双');
    const m = /(\d+)\s*(?:[-–—~至]\s*(\d+))?/.exec(part);
    if (!m) continue;
    const start = Number(m[1]);
    const end = m[2] ? Number(m[2]) : start;
    if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || end - start > 60 || start <= 0 || end > 60) continue;
    for (let w = start; w <= end; w++) {
      if (odd && w % 2 === 0) continue;
      if (even && w % 2 === 1) continue;
      weeks.add(w);
    }
  }
  return [...weeks].sort((a, b) => a - b);
}

function sectionRanges(text) {
  return String(text || '').split(/[,，、;；]/).flatMap((part) => {
    const nums = (part.match(/\d+/g) || []).map(Number);
    return nums.length && nums.every((n) => n >= 1 && n <= 30) ? [[Math.min(...nums), Math.max(...nums)]] : [];
  });
}

export function parseSections(text) {
  const ranges = sectionRanges(text);
  return ranges.length === 1 ? ranges[0] : null;
}

export function weeksText(weeks) {
  const sorted = [...new Set(weeks)].sort((a, b) => a - b);
  if (!sorted.length) return '';
  const parts = [];
  let start = sorted[0];
  let prev = start;
  const flush = () => parts.push(start === prev ? `${start}` : `${start}-${prev}`);
  for (const w of sorted.slice(1)) {
    if (w === prev + 1) { prev = w; continue; }
    flush(); start = w; prev = w;
  }
  flush();
  return `${parts.join(',')}周`;
}

const pad = (n) => String(n).padStart(2, '0');

export function hm(text) {
  const m = /^(\d{1,2}):(\d{2})$/.exec(String(text || '').trim());
  if (!m) return null;
  const h = Number(m[1]); const mi = Number(m[2]);
  if (h > 23 || mi > 59) return null;
  return `${pad(h)}:${pad(mi)}`;
}

const str = (v) => (v === undefined || v === null ? '' : String(v)).trim();

// ---------------------------------------------------------------- 统一输出

function course(c) {
  return {
    name: str(c.name), code: str(c.code), teacher: str(c.teacher), room: str(c.room), campus: str(c.campus),
    day: c.day, startSection: c.startSection, endSection: c.endSection,
    ...(c.startTime && c.endTime ? { startTime: c.startTime, endTime: c.endTime } : {}),
    ...(str(c.note) ? { note: str(c.note) } : {}),
    weeks: c.weeks, weeksText: str(c.weeksText) || weeksText(c.weeks),
    credit: str(c.credit), assessment: str(c.assessment), classGroup: str(c.classGroup),
  };
}

export function build(school, term, courses, { extra = [], periods = null, calendar = null } = {}) {
  const seen = new Set();
  const list = courses
    .filter((c) => str(c.name) && c.weeks.length && c.day >= 1 && c.day <= 7 && c.startSection >= 1 && c.startSection <= 30 && c.endSection >= c.startSection)
    .map(course)
    .filter((c) => { const k = JSON.stringify(c); if (seen.has(k)) return false; seen.add(k); return true; })
    .sort((a, b) => a.day - b.day || a.startSection - b.startSection || a.name.localeCompare(b.name));
  requireCourses(list, '没有可用的排课记录，请确认学期。');
  const known = new Set((periods || []).filter((p) => p.end > p.start).map((p) => p.n));
  const missing = list.some((c) => {
    if (c.startTime) return false;
    for (let n = c.startSection; n <= c.endSection; n++) if (!known.has(n)) return true;
    return false;
  });
  return {
    scheduleId: crypto.randomUUID(),
    rawTermCode: term.rawTermCode || null,
    periodSource: missing ? 'unconfirmed' : 'school',
    term: { xnm: String(term.year), xqm: appCode(term.index) },
    courses: list,
    extra,
    periods: periods && periods.length ? periods : null,
    calendar: calendar ? { start: calendar[0], end: calendar[1] } : null,
    exams: null,
    fetchedAt: new Date().toISOString(),
    school: school.id,
    source: school.sys,
  };
}

function requireCourses(courses, hint) {
  if (!courses.length) throw new ParseError(`没有识别到任何课程。${hint}`, 'EMPTY');
}

// ---------------------------------------------------------------- 正方

export function parseZhengfang(school, p) {
  const list = Array.isArray(p.kbList) ? p.kbList : null;
  if (!list) throw new ParseError('教务返回的数据里没有课表（kbList），可能还没登录教务系统。', 'NO_KBLIST');
  if (!list.length) throw new ParseError('所选学期暂未排课，请在教务书签浮层切换学年、学期后重新读取。', 'EMPTY');
  const warnings = [];
  const courses = [];
  let skipped = 0;
  for (const o of list) {
    const ranges = sectionRanges(str(o.jcs) || str(o.jc));
    const day = Number(o.xqj);
    if (!ranges.length || !(day >= 1 && day <= 7)) { skipped++; continue; }
    const zcd = str(o.zcd);
    for (const sec of ranges) courses.push({
      name: o.kcmc, code: str(o.kch_id) || str(o.kch), teacher: str(o.xm) || o.jsxm, room: o.cdmc, campus: o.xqmc,
      day, startSection: sec[0], endSection: sec[1], weeks: parseWeeks(zcd), weeksText: zcd,
      credit: o.xf, assessment: o.khfsmc, classGroup: o.jxbmc,
    });
  }
  if (skipped) warnings.push(`有 ${skipped} 条记录缺少星期或节次，已跳过`);
  if (list.length) requireCourses(courses, `教务返回了 ${list.length} 条记录，但格式认不出来。`);
  const noWeeks = courses.filter((c) => !c.weeks.length).length;
  if (noWeeks) warnings.push(`有 ${noWeeks} 门课的周次认不出来`);
  const extra = (p.sjkList || []).map(str).filter(Boolean);
  const xqm = str(p.xqm);
  const index = (school.terms || {})[xqm] || { 3: 1, 12: 2, 16: 3 }[xqm] || 1;
  const term = { year: Number(p.xnm) || termByDate().year, index, rawTermCode: xqm };
  let periods = null;
  if (Array.isArray(p.rjc)) {
    periods = p.rjc.map((x) => ({ n: Number(x.jcmc), start: hm(x.qssj), end: hm(x.jssj), part: str(x.rsdmc) }))
      .filter((x) => x.n > 0 && x.start && x.end).sort((a, b) => a.n - b.n);
    if (!periods.length) { periods = null; warnings.push('节次时间没解析出来'); }
  }
  let calendar = null;
  const dates = /(\d{4})[-–—]\d{4}学年第?([123一二三])学期[（(](\d{4}-\d{2}-\d{2})[至~～](\d{4}-\d{2}-\d{2})[）)]/g;
  for (const [, year, semester, start, end] of str(p.calendarText).matchAll(dates)) {
    if (Number(year) === term.year && termIndexFromName(semester) === term.index) { calendar = [start, end]; break; }
  }
  return {
    data: build(school, term, courses, { extra, periods, calendar }),
    warnings,
    stats: { 记录数: list.length, 跳过: skipped, 课程数: courses.length, 实践课: extra.length, 节次时间: periods ? periods.length : '无', 开学日期: calendar ? '已读到' : '未读到', 学期代码: xqm },
  };
}

// ---------------------------------------------------------------- 树维 EAMS

export function termFromText(text) {
  const m = /(\d{4})-(\d{4})\s*学年\s*(?:度)?\s*(第?\s*[1-3一二三]\s*学期|[春秋夏]季?学期)/.exec(String(text || ''));
  if (!m) return null;
  const idx = termIndexFromName(m[3].replace(/ /g, ''));
  return idx ? { year: Number(m[1]), index: idx } : null;
}

export function weeksFromBits(bits) {
  const b = String(bits || '');
  if (!/^[01]{5,}$/.test(b)) return parseWeeks(b);
  const shift = b[0] === '1' ? 1 : 0;
  const out = [];
  for (let i = 0; i < b.length; i++) if (b[i] === '1' && i + shift >= 1 && i + shift <= 40) out.push(i + shift);
  return out;
}

export function splitCourseName(text) {
  const t = str(text);
  const m = /^(.*?)\s*[(（]([A-Za-z0-9._-]{3,})[)）]\s*$/.exec(t);
  return m && m[1].trim() ? [m[1].trim(), m[2]] : [t, ''];
}

function contiguous(sorted) {
  const out = [];
  if (!sorted.length) return out;
  let start = sorted[0]; let prev = start;
  for (const s of sorted.slice(1)) {
    if (s === prev + 1) { prev = s; continue; }
    out.push([start, prev]); start = s; prev = s;
  }
  out.push([start, prev]);
  return out;
}

function eamsCourses(activities, warnings) {
  const courses = [];
  let noWeeks = 0;
  for (const a of activities) {
    const weeks = weeksFromBits(a.weeks);
    if (!weeks.length) noWeeks++;
    const [name, code] = splitCourseName(a.courseName);
    const byDay = new Map();
    for (const [d, s] of a.slots) { if (!byDay.has(d)) byDay.set(d, new Set()); byDay.get(d).add(s); }
    for (const [day, secs] of byDay) {
      for (const [a0, b0] of contiguous([...secs].sort((x, y) => x - y))) {
        courses.push({ name, code, teacher: a.teacher, room: a.room, day: day + 1, startSection: a0 + 1, endSection: b0 + 1, weeks });
      }
    }
  }
  if (noWeeks) warnings.push(`有 ${noWeeks} 门课的周次认不出来`);
  return courses;
}

export function periodsFromTimes(times, unitCount) {
  const found = [];
  const seen = new Set();
  for (const t of times || []) {
    const m = /(\d{1,2}:\d{2})\s*[-~—–至]\s*(\d{1,2}:\d{2})/.exec(t);
    if (!m) continue;
    const s = hm(m[1]); const e = hm(m[2]);
    if (!s || !e || seen.has(s + e)) continue;
    seen.add(s + e); found.push([s, e]);
  }
  if (found.length < 4 || found.length > 16) return null;
  if (unitCount && found.length !== unitCount) return null;
  for (let i = 1; i < found.length; i++) if (found[i - 1][0] >= found[i][0]) return null;
  return found.map(([start, end], i) => ({ n: i + 1, start, end, part: '' }));
}

/** 页面里还活着的 table0：{ unitCount, cells:[{ i, acts:[{courseName, teacherName, roomName, vaildWeeks}] }] } */
function eamsLive(school, p, term) {
  const warnings = [];
  const unitCount = Number(p.live.unitCount) || 0;
  if (unitCount <= 0) throw new ParseError('页面里的课表对象缺少每天节数（unitCount）。', 'NO_UNITCOUNT');
  const byKey = new Map();
  for (const cell of p.live.cells || []) {
    const idx = Number(cell.i);
    if (!(idx >= 0)) continue;
    for (const a of cell.acts || []) {
      const weeks = str(a.vaildWeeks) || str(a.validWeeks);
      const key = [a.courseName, a.teacherName, a.roomName, weeks].join('\u0001');
      if (!byKey.has(key)) byKey.set(key, { teacher: str(a.teacherName), courseName: str(a.courseName), room: str(a.roomName), weeks, slots: [] });
      byKey.get(key).slots.push([Math.floor(idx / unitCount), idx % unitCount]);
    }
  }
  const courses = eamsCourses([...byKey.values()], warnings);
  requireCourses(courses, '页面里的课表对象是空的，请确认打开的是课表页并且已经选好学期。');
  const periods = periodsFromTimes(p.times, unitCount);
  return { data: build(school, term, courses, { periods }), warnings, stats: { 课程数: courses.length, 每天节数: unitCount, 来源: '页面对象' } };
}

function unescapeJs(s) {
  return s.replace(/\\u([0-9a-fA-F]{4})/g, (_, h) => String.fromCharCode(parseInt(h, 16)))
    .replace(/\\"/g, '"').replace(/\\'/g, "'").replace(/\\n/g, '\n').replace(/\\\\/g, '\\');
}

function splitArgs(src, from) {
  const args = [];
  let cur = '';
  let depth = 0;
  let quote = null;
  const push = () => {
    const raw = cur.trim();
    const m = /^(["'])((?:\\.|(?!\1).)*)\1$/s.exec(raw);
    args.push(m ? { s: unescapeJs(m[2]) } : { e: raw });
    cur = '';
  };
  const limit = Math.min(src.length, from + 4000);
  for (let i = from; i < limit; i++) {
    const c = src[i];
    if (quote) {
      cur += c;
      if (c === '\\' && i + 1 < limit) { cur += src[i + 1]; i++; continue; }
      if (c === quote) quote = null;
    } else if (c === '"' || c === "'") { quote = c; cur += c; }
    else if ('([{'.includes(c)) { depth++; cur += c; }
    else if (')]}'.includes(c)) { if (depth === 0) { push(); return args; } depth--; cur += c; }
    else if (c === ',') { if (depth === 0) push(); else cur += c; }
    else cur += c;
  }
  return args;
}

/** courseTable 页面里的 TaskActivity 脚本 */
function eamsScript(school, p, term) {
  const html = String(p.scripts || '');
  const warnings = [];
  let unitCount = Number((/unitCount\s*=\s*(\d+)/.exec(html) || [])[1]) || null;
  if (!unitCount) {
    const total = Number((/new\s+CourseTable\(\s*[^,()]+\s*,\s*(\d+)\s*\)/.exec(html) || [])[1]);
    if (total && total % 7 === 0) unitCount = total / 7;
  }
  const events = [];
  for (const m of html.matchAll(/actTeachers\s*=\s*\[(.*?)\]\s*;/gs)) events.push({ pos: m.index, kind: 0, m });
  for (const m of html.matchAll(/new\s+TaskActivity\s*\(/g)) events.push({ pos: m.index, kind: 1, m });
  for (const m of html.matchAll(/index\s*=\s*(\d+)\s*\*\s*unitCount\s*\+\s*(\d+)/g)) events.push({ pos: m.index, kind: 2, m });
  for (const m of html.matchAll(/activities\[(\d+)\]\s*\[/g)) events.push({ pos: m.index, kind: 3, m });
  events.sort((a, b) => a.pos - b.pos);
  const acts = [];
  let teachers = [];
  let current = null;
  let bad = 0;
  for (const ev of events) {
    if (ev.kind === 0) {
      teachers = [...ev.m[1].matchAll(/name\s*:\s*"((?:[^"\\]|\\.)*)"/g)].map((x) => unescapeJs(x[1]));
    } else if (ev.kind === 1) {
      const args = splitArgs(html, ev.pos + ev.m[0].length);
      const w = args.findIndex((a) => a.s !== undefined && /^[01]{10,}$/.test(a.s));
      const s = (i) => (args[i] && args[i].s !== undefined ? args[i].s : '');
      let act = null;
      if (w >= 4) {
        const t = args[1];
        const teacher = t ? (t.s !== undefined ? t.s : /teacher/i.test(t.e) ? teachers.join(',') : '') : '';
        const name = s(w - 3) || s(3);
        if (name.trim()) act = { teacher, courseName: name, room: s(w - 1), weeks: s(w), slots: [] };
      }
      if (act) acts.push(act); else bad++;
      current = act;
    } else if (ev.kind === 2) {
      if (current) current.slots.push([Number(ev.m[1]), Number(ev.m[2])]);
    } else if (ev.kind === 3 && unitCount) {
      const idx = Number(ev.m[1]);
      if (current) current.slots.push([Math.floor(idx / unitCount), idx % unitCount]);
    }
  }
  if (bad) warnings.push(`有 ${bad} 条排课脚本参数认不出来`);
  const courses = eamsCourses(acts, warnings);
  requireCourses(courses, events.some((e) => e.kind === 1) ? '课表脚本格式和预期不一样。' : '页面里没有课表脚本（TaskActivity），可能打开的不是课表页。');
  const periods = periodsFromTimes(p.times, unitCount);
  return {
    data: build(school, term, courses, { periods }),
    warnings,
    stats: { 排课脚本: events.filter((e) => e.kind === 1).length, 课程数: courses.length, 每天节数: unitCount || '未知', 来源: '课表脚本' },
  };
}

export function parseEams(school, p, today = new Date()) {
  const fromText = termFromText(p.termText);
  const term = fromText || termByDate(today);
  if (/^[0-9]{1,12}$/.test(p.semesterId)) term.rawTermCode = String(p.semesterId);
  const r = p.live ? eamsLive(school, p, term) : p.scripts ? eamsScript(school, p, term) : null;
  if (!r) throw new ParseError('当前页面里没找到课表。请在教务里打开「我的课表」，等课表显示出来再点书签。', 'NO_TABLE');
  if (!fromText) r.warnings.push(`没读到学期名称，按日期当作 ${termLabel(term)}`);
  return r;
}

// ---------------------------------------------------------------- 强智

/**
 * 书签在页面里已经把表格拆好：
 * { termValue:"2025-2026-1", header:[表头文字], rows:[{ label, cells:[[{ lines:[…], fonts:{title:text} }]] }] }
 */
export function parseQiangzhi(school, p, today = new Date()) {
  const warnings = [];
  const DAY = { 一: 1, 二: 2, 三: 3, 四: 4, 五: 5, 六: 6, 日: 7, 天: 7 };
  let dayColumns = null;
  const header = p.header || [];
  if (header.filter((t) => /星期|^周[一二三四五六日天]/.test(t)).length >= 5) {
    dayColumns = header.slice(1).map((t) => DAY[(/(?:星期|周)([一二三四五六日天])/.exec(t) || [])[1]] || 0);
  } else {
    warnings.push('没找到星期表头，按第 1 列是周一处理');
  }
  const courses = [];
  const periods = [];
  let blocks = 0;
  (p.rows || []).forEach((row, dataRow) => {
    const label = str(row.label);
    const inParen = (/\(([^)]*)\)/.exec(label) || [])[1] || '';
    const labelSecs = (inParen.match(/\d{1,2}/g) || []).map(Number).filter((n) => n >= 1 && n <= 20);
    const rowSecs = labelSecs.length ? [Math.min(...labelSecs), Math.max(...labelSecs)] : [dataRow * 2 + 1, dataRow * 2 + 2];
    const tm = /(\d{1,2}:\d{2})\s*[-~—–]\s*(\d{1,2}:\d{2})/.exec(label);
    if (tm && hm(tm[1]) && hm(tm[2])) for (let n = rowSecs[0]; n <= rowSecs[1]; n++) periods.push({ n, start: hm(tm[1]), end: hm(tm[2]), part: '' });
    (row.cells || []).forEach((cell, col) => {
      const day = (dayColumns && dayColumns[col]) || col + 1;
      if (day < 1 || day > 7) return;
      for (const b of cell || []) {
        const lines = (b.lines || []).map(str).filter(Boolean);
        if (!lines.length) continue;
        blocks++;
        const fonts = Object.entries(b.fonts || {});
        const font = (re) => { const f = fonts.find(([k]) => re.test(k)); return f ? str(f[1]) : null; };
        const name = lines[0];
        const teacher = font(/老师|教师/) ?? (lines[1] || '');
        const weekRaw = font(/周次/) ?? (lines.find((l) => l.includes('周')) || '');
        const room = font(/教室|地点/) ?? ([...lines.slice(1)].reverse().find((l) => !l.includes('周') && l !== teacher) || '');
        const bracket = (/\[([^\]]*节)\]/.exec(weekRaw) || [])[1];
        const ranges = sectionRanges(bracket);
        if (!ranges.length) ranges.push(rowSecs);
        const wt = weekRaw.replace(/\[[^\]]*\]/g, '').trim();
        for (const secs of ranges) courses.push({ name, teacher, room, day, startSection: secs[0], endSection: secs[1], weeks: parseWeeks(wt), weeksText: wt });
      }
    });
  });
  requireCourses(courses, blocks ? '课表格子格式和预期不一样。' : '页面里没有课表格子（kbcontent），可能打开的不是「学期理论课表」。');
  const tv = /^(\d{4})-\d{4}-([A-Za-z0-9_-]{1,24})$/.exec(str(p.termValue));
  const term = tv ? { year: Number(tv[1]), index: Number(tv[2]) || 1, rawTermCode: tv[0] } : termByDate(today);
  if (!tv) warnings.push(`没找到学期选择，按日期当作 ${termLabel(term)}`);
  const uniq = [...new Map(periods.map((x) => [x.n, x])).values()].sort((a, b) => a.n - b.n);
  return {
    data: build(school, term, courses, { periods: uniq.length >= 4 ? uniq : null }),
    warnings,
    stats: { 表格行: (p.rows || []).length, 课表格子: blocks, 课程数: courses.length, 节次时间: uniq.length >= 4 ? uniq.length : '无' },
  };
}

// ---------------------------------------------------------------- 西浦 TimetablePlus

const iso = (d) => `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())}`;
const utcDate = (s) => new Date(`${s}T00:00:00Z`);
const addDays = (d, n) => new Date(d.getTime() + n * 864e5);

/** 西浦校历：第 1 教学周的周一、不上课的自然周（秋季第 4 周是国庆）。新学期校历出来后在这里加一行，和 App 的 XjtluParser 保持一致 */
export const XJTLU_CALENDARS = [
  { year: 2025, index: 1, firstMonday: '2025-09-08', skipped: [4], teachingWeeks: 13 },
  { year: 2025, index: 2, firstMonday: '2026-03-02', skipped: [], teachingWeeks: 13 },
  { year: 2026, index: 1, firstMonday: '2026-09-07', skipped: [4], teachingWeeks: 13 },
];

export function naturalWeek(cal, teaching) {
  let natural = 0; let counted = 0;
  while (counted < teaching) { natural++; if (!cal.skipped.includes(natural)) counted++; }
  return natural;
}

export function calendarLastDay(cal) {
  return iso(addDays(utcDate(cal.firstMonday), naturalWeek(cal, cal.teachingWeeks) * 7 - 1));
}

export function pickXjtluTerm(today) {
  const t = utcDate(`${today.getFullYear()}-${pad(today.getMonth() + 1)}-${pad(today.getDate())}`);
  const hit = XJTLU_CALENDARS.find((c) => t >= addDays(utcDate(c.firstMonday), -21) && t <= addDays(utcDate(calendarLastDay(c)), 35));
  if (hit) return { term: { year: hit.year, index: hit.index }, cal: hit };
  const g = termByDate(today);
  return { term: g, cal: XJTLU_CALENDARS.find((c) => c.year === g.year && c.index === g.index) || null };
}

/** "2000-01-01T01:00:00Z" 是 UTC，换成北京时间（UTC+8）；"09:00" 这种不带时区的当作北京时间。返回当天的分钟数 */
export function beijingMinutes(raw) {
  const s = str(raw);
  if (!s) return null;
  const plain = /^(\d{1,2}):(\d{2})(?::\d{2})?$/.exec(s);
  if (plain) { const h = +plain[1]; const m = +plain[2]; return h < 24 && m < 60 ? h * 60 + m : null; }
  if (/[zZ]$|[+-]\d{2}:?\d{2}$/.test(s)) {
    const t = Date.parse(s);
    if (Number.isNaN(t)) return null;
    const d = new Date(t + 8 * 3600e3);
    return d.getUTCHours() * 60 + d.getUTCMinutes();
  }
  const local = /T(\d{2}):(\d{2})/.exec(s);
  return local ? +local[1] * 60 + +local[2] : null;
}

const CAMPUS = { SIP: '独墅湖校区', TC: '太仓校区' };

const clockText = (minutes) => [Math.floor(minutes / 60), minutes % 60].map(pad).join(':');

export function parseXjtlu(school, p, today = new Date()) {
  const list = Array.isArray(p.activities) ? p.activities : null;
  if (!list) throw new ParseError('西浦课表接口返回的不是课表数据。请在 e-Bridge 里重新打开「My Personal Class Timetable」再试。', 'XJTLU_NOT_JSON');
  const warnings = [];
  const pick = (o, ...keys) => {
    for (const k of keys) {
      const v = o[k];
      if (v === undefined || v === null) continue;
      const s = Array.isArray(v) ? v.map((x) => (x && typeof x === 'object' ? x.name : x)).join('、') : String(v);
      if (s.trim() && s.trim() !== 'null') return s.trim();
    }
    return '';
  };
  const rawDays = list.map((o) => parseInt(pick(o, 'scheduledDay', 'day', 'weekday'), 10)).filter((n) => !Number.isNaN(n));
  const oneBased = rawDays.length > 0 && !rawDays.includes(0) && rawDays.includes(7);
  if (oneBased) warnings.push('接口里的星期像是从 1 开始编号，已按 1 = 周一处理，请核对一下星期。');
  let dropped = 0;
  const entries = [];
  for (const o of list) {
    const dayRaw = parseInt(pick(o, 'scheduledDay', 'day', 'weekday'), 10);
    const start = beijingMinutes(pick(o, 'startTime', 'start'));
    const end = beijingMinutes(pick(o, 'endTime', 'end'));
    const code = pick(o, 'moduleId', 'moduleCode', 'module');
    if (Number.isNaN(dayRaw) || start === null || end === null || end <= start || !code) { dropped++; continue; }
    const type = pick(o, 'activityType', 'type');
    const location = pick(o, 'location', 'room');
    const prefix = (/^([A-Za-z]{2,4})-/.exec(location) || [])[1] || '';
    const pattern = pick(o, 'weekPattern', 'weeks');
    entries.push({
      name: [pick(o, 'moduleName', 'moduleTitle', 'title') || code, type].filter(Boolean).join(' '),
      code,
      teacher: [...new Set(pick(o, 'staff', 'staffName', 'teacher').split(/[,，;]/).map((x) => x.trim()).filter(Boolean))].join('、'),
      room: prefix ? location.slice(prefix.length + 1).trim() : location,
      campus: prefix ? CAMPUS[prefix.toUpperCase()] || prefix : '',
      day: oneBased ? dayRaw : dayRaw + 1,
      start, end, teaching: parseWeeks(pattern), group: pick(o, 'activityName', 'groupName', 'group'),
    });
  }
  if (dropped) warnings.push(`有 ${dropped} 条记录缺星期、时间或课程代码，已跳过。`);
  if (!entries.length) throw new ParseError('西浦课表里这个学期没有排课记录。如果 TimetablePlus 网页里其实有课，请把诊断报告发给开发者。', 'EMPTY');

  // 一小时一节：最早的课所在的整点是第 1 节（最晚从 9 点开始算）
  const baseHour = Math.min(9, ...entries.map((e) => Math.floor(e.start / 60)));
  const lastHour = Math.max(...entries.map((e) => Math.floor((e.end - 1) / 60)));
  const offHour = entries.filter((e) => e.start % 60 !== 0).length;
  if (offHour) warnings.push(`有 ${offHour} 门次课不是整点开始，已放进开始时间所在的那一节，具体时间以学校为准。`);
  const endsAt50 = entries.filter((e) => e.end % 60 === 50).length * 2 >= entries.length;
  const periods = [];
  for (let h = baseHour; h <= lastHour; h++) {
    periods.push({ n: h - baseHour + 1, start: `${pad(h)}:00`, end: endsAt50 ? `${pad(h)}:50` : h >= 23 ? '23:59' : `${pad(h + 1)}:00`, part: '' });
  }

  const { term, cal } = pickXjtluTerm(today);
  if (!cal) warnings.push('还没有这个学期的西浦教学周对照表，周次暂时按教学周连续排。国庆、春假等放假周前后可能对不上，请在下面核对「今天是第几周」。');
  else if (cal.skipped.length) warnings.push(`周次已换成自然周：第 ${Math.min(...cal.skipped)} 周放假不上课，所以从那以后这里的周数比西浦的教学周大 1。`);
  const noWeeks = entries.filter((e) => !e.teaching.length).length;
  if (noWeeks) warnings.push(`有 ${noWeeks} 门次课没写上课周，已跳过。`);
  const courses = entries.filter((e) => e.teaching.length).map((e) => {
    const natural = cal ? e.teaching.map((t) => naturalWeek(cal, t)) : e.teaching;
    const startSection = Math.floor(e.start / 60) - baseHour + 1;
    const endSection = Math.max(startSection, Math.floor((e.end - 1) / 60) - baseHour + 1);
    const changed = natural.some((w, i) => w !== e.teaching[i]);
    return {
      name: e.name, code: e.code, teacher: e.teacher, room: e.room, campus: e.campus, day: e.day, startSection, endSection,
      startTime: clockText(e.start), endTime: clockText(e.end),
      weeks: natural, weeksText: changed ? `${weeksText(natural)}（西浦教学周 ${weeksText(e.teaching)}）` : weeksText(natural), classGroup: e.group,
    };
  });
  requireCourses(courses, '西浦课表里的课都没有上课周信息。');
  return {
    data: build(school, term, courses, { periods, calendar: cal ? [cal.firstMonday, calendarLastDay(cal)] : null }),
    warnings,
    stats: { 接口记录数: list.length, 第1节: `${pad(baseHour)}:00`, 节数: periods.length, 教学周对照: cal ? `有（${termLabel(cal)}）` : '没有' },
  };
}

// ---------------------------------------------------------------- 新 URP

// 学生信息可能和课表同级。仅沿已知的课程容器下钻，不回传原对象或异常文本。
export function parseUrp(school, payload, today = new Date()) {
  const courses = [];
  const warnings = [];
  let skipped = 0;
  const scalar = (v) => typeof v === 'string' || typeof v === 'number' ? String(v).trim() : '';
  const number = (s) => /^\d{1,2}$/.test(s) ? Number(s) : 0;
  const teachers = (v) => (Array.isArray(v) ? v : [v]).map(scalar).filter(Boolean).join('、');

  function meeting(course, slot) {
    const get = (key) => scalar(slot?.[key]) || scalar(course[key]);
    const day = number(get('classDay'));
    const startSection = number(get('classSessions'));
    const count = number(get('continuingSession'));
    const endSection = startSection + count - 1;
    const bits = get('classWeek');
    // URP 的第一位就是第 1 周，无树维位串的占位符。
    const weeks = /^[01]{1,60}$/.test(bits)
      ? [...bits].flatMap((v, i) => v === '1' ? [i + 1] : [])
      : parseWeeks(get('weekDescription'));
    const name = get('courseName');
    if (!slot || typeof slot !== 'object' || Array.isArray(slot) || !name || !weeks.length || day < 1 || day > 7 || startSection < 1 || count < 1 || endSection > 30) {
      skipped++;
      return;
    }
    const campus = get('campusName');
    const stripCampus = (s) => s.startsWith(campus) ? s.slice(campus.length).trim() : s;
    const building = stripCampus(get('teachingBuildingName'));
    const room = stripCampus(get('classroomName'));
    const teacher = teachers(slot.attendClassTeacher) || teachers(slot.teacher)
      || teachers(course.attendClassTeacher) || teachers(course.teacher);
    courses.push({
      name, day, startSection, endSection, weeks, campus,
      code: get('courseNumber') || get('courseCode') || get('courseNo'),
      credit: get('unit'), room: room.startsWith(building) ? room : building + room,
      teacher: [...new Set(teacher.split(/[,，、;；]/).map((s) => s.trim()).filter(Boolean))].join('、'),
    });
  }

  function visit(node, depth) {
    if (!node || depth > 8) { skipped++; return; }
    if (Array.isArray(node)) {
      for (const child of node) visit(child, depth + 1);
    } else if (node.timeAndPlaceList !== undefined || node.courseName !== undefined) {
      const slots = node.timeAndPlaceList;
      if (Array.isArray(slots) && slots.length) {
        for (const slot of slots) meeting(node, slot);
      } else if (node.classDay !== undefined) meeting(node, node);
      else skipped++;
    } else {
      for (const key of ['dateList', 'selectCourseList', 'xkxx', 'data', 'result']) {
        if (node[key] && typeof node[key] === 'object') visit(node[key], depth + 1);
      }
    }
  }
  visit(payload, 0);
  if (skipped) warnings.push('已跳过 ' + skipped + ' 条缺少排课信息或星期、节次、周次无效的记录。');
  const termCode = scalar(payload?.semester);
  const term = /^20\d{2}-20\d{2}-[123]$/.test(termCode)
    ? { year: Number(termCode.slice(0, 4)), index: Number(termCode.at(-1)), rawTermCode: termCode }
    : termByDate(today);
  if (!term.rawTermCode) warnings.push('学期按日期推测，请核对当前教学周。');
  const data = build(school, term, courses);
  return { data, warnings, stats: { 课程数: data.courses.length, 跳过: skipped } };
}

// ---------------------------------------------------------------- 总入口

export const PAYLOAD_TAG = 'kb-multi-payload';

/** 粘贴进来的文字 → payload 对象。可以是书签复制的 JSON，也可以是带 #import= 的测试页网址 */
export function readPayload(text) {
  let s = str(text);
  const hashAt = s.indexOf('#import=');
  if (hashAt >= 0) s = decodeURIComponent(s.slice(hashAt + 8));
  const start = s.indexOf('{');
  const end = s.lastIndexOf('}');
  if (start < 0 || end <= start) throw new ParseError('粘贴的内容不是书签复制出来的数据。请在学校页面点书签，按「复制」后再粘贴到这里。', 'NOT_PAYLOAD');
  let p;
  try { p = JSON.parse(s.slice(start, end + 1)); } catch { throw new ParseError('粘贴的数据不完整，可能只复制了一部分。请回到学校页面重新复制。', 'BAD_JSON'); }
  if (!p || p.tag !== PAYLOAD_TAG) throw new ParseError('粘贴的内容不是书签复制出来的数据。', 'NOT_PAYLOAD');
  if (p.error) throw new ParseError(`书签在学校页面里没读到课表：${p.error}`, 'GRAB_FAILED');
  return p;
}

export function parsePayload(school, p, today = new Date()) {
  switch (p.sys) {
    case 'zhengfang': return parseZhengfang(school, p);
    case 'urp': return parseUrp(school, p, today);
    case 'eams': return parseEams(school, p, today);
    case 'qiangzhi': return parseQiangzhi(school, p, today);
    case 'timetableplus': return parseXjtlu(school, p, today);
    default: throw new ParseError('书签没认出这是哪种教务系统。请把诊断报告发给开发者。', 'UNKNOWN_SYS');
  }
}

// ---------------------------------------------------------------- 第几周

const mondayOf = (d) => { const x = utcDate(iso(d)); return addDays(x, -((x.getUTCDay() + 6) % 7)); };
export const localIso = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;

export function weekOf(startIso, today) {
  const t = mondayOf(utcDate(localIso(today)));
  const s = mondayOf(utcDate(startIso));
  return Math.floor((t - s) / (7 * 864e5)) + 1;
}

export function maxWeek(data) {
  let m = 0;
  for (const c of data.courses || []) for (const w of c.weeks || []) m = Math.max(m, w);
  return Math.max(16, m);
}

export function guessWeek(data, today) {
  if (data.calendar && data.calendar.start) return Math.min(30, Math.max(1, weekOf(data.calendar.start, today)));
  const year = Number(data.term && data.term.xnm) || today.getFullYear();
  const xqm = data.term && data.term.xqm;
  const start = xqm === '12' ? `${year + 1}-02-24` : xqm === '16' ? `${year + 1}-07-01` : `${year}-09-01`;
  return Math.min(30, Math.max(1, weekOf(start, today)));
}

/** 同学说「今天是第几周」→ 倒推第 1 周的周一，写进 calendar */
export function applyWeek(data, today, week) {
  const w = Math.min(30, Math.max(1, week));
  const start = addDays(mondayOf(utcDate(localIso(today))), -(w - 1) * 7);
  const end = addDays(start, maxWeek(data) * 7 - 1);
  return { ...data, calendar: { start: iso(start), end: iso(end) } };
}

// ---------------------------------------------------------------- 诊断脱敏（和 App 的 DiagRedact 同一套规则）

const SAFE_QUERY = new Set(['gnmkdm', 'dotype', 'layout', 'localekey', 'datatype', 'setting.kind']);

export function redactDigits(text) {
  return String(text).replace(/\d{5,}/g, (v) => v.slice(0, 2) + '*'.repeat(v.length - 4) + v.slice(-2));
}

export function redactUrl(raw) {
  if (!raw) return '';
  const noFrag = String(raw).split('#')[0];
  const base = noFrag.split('?')[0].replace(/;jsessionid=[^/?;]*/gi, '')
    .split('/').map((seg) => (seg.length > 32 && /^[A-Za-z0-9_\-=.]+$/.test(seg) ? '…' : seg)).join('/');
  const query = noFrag.includes('?') ? noFrag.slice(noFrag.indexOf('?') + 1) : '';
  const kept = query.split('&').filter(Boolean).map((pair) => {
    const key = pair.split('=')[0];
    return SAFE_QUERY.has(key.toLowerCase()) ? `${key}=${pair.slice(key.length + 1).slice(0, 24)}` : `${key}=…`;
  }).join('&');
  return redactDigits(kept ? `${base}?${kept}` : base).slice(0, 200);
}

export function redactText(raw, max = 300) {
  if (raw === undefined || raw === null || raw === '') return '';
  let s = String(raw).replace(/https?:\/\/[^\s"'<>]+/g, (u) => redactUrl(u));
  s = s.replace(/\b([A-Za-z_.]*(?:password|passwd|pwd|token|ticket|cookie|jsessionid|session|secret)[A-Za-z_.]*)\s*[=:]\s*[^\s&;,]+/gi, '$1=…');
  s = s.replace(/\bST-[A-Za-z0-9\-_.]+/g, 'ST-…').replace(/\bTGT-[A-Za-z0-9\-_.]+/g, 'TGT-…');
  s = s.replace(/\b[A-Za-z0-9_-]{40,}\b/g, '…');
  s = s.replace(/[0-9a-fA-F]{32,}/g, '…');
  s = redactDigits(s);
  return s.length > max ? `${s.slice(0, max)}…` : s;
}
