import {
  build, ParseError, parseWeeks, parseZhengfang, parseEams, parseQiangzhi, parseUrp, termByDate, appCode,
} from './parsers.mjs';

export const MAX_FILE_BYTES = 2 * 1024 * 1024;
const bad = (message, code = 'LOCAL_FORMAT') => { throw new ParseError(message, code); };

function csvRows(text) {
  const rows = [];
  let row = [], field = '', quoted = false, closed = false;
  for (let i = 0; i <= text.length; i++) {
    const c = text[i] ?? '\n';
    if (quoted) {
      if (c !== '"') field += c;
      else if (text[i + 1] === '"') { field += '"'; i++; }
      else { quoted = false; closed = true; }
    } else if (c === ',' || c === '\n' || c === '\r') {
      row.push(field.trim());
      if (row.length > 64 || rows.length > 2000) bad('CSV 最多支持 2000 条记录、64 列。');
      field = ''; closed = false;
      if (c !== ',') {
        if (row.some(Boolean)) rows.push(row);
        row = [];
        if (c === '\r' && text[i + 1] === '\n') i++;
      }
    } else if (c === '"' && !field && !closed) quoted = true;
    else if (closed || c === '"') bad('CSV 引号格式有误，字段内的双引号请写两次。');
    else field += c;
  }
  if (quoted) bad('CSV 中的引号没有闭合。');
  return rows;
}

const aliases = {
  name: ['课程名', '课程名称', '课程', 'course', 'coursename', 'name'],
  day: ['星期', '星期几', 'day', 'weekday'],
  start: ['开始节次', '起始节次', '开始节', 'start', 'startsection'],
  end: ['结束节次', '结束节', 'end', 'endsection'],
  weeks: ['周次', '上课周次', 'weeks', 'week'],
  room: ['教室', '上课地点', '地点', 'room', 'classroom'],
  teacher: ['教师', '老师', '任课教师', 'teacher'],
  campus: ['校区', 'campus'],
  note: ['备注', 'note', 'notes', 'remark'],
};
const weekdays = ['monday', 'tuesday', 'wednesday', 'thursday', 'friday', 'saturday', 'sunday'];
const weekPart = /^(?:第\s*)?\d{1,2}(?:\s*[-–—~至]\s*\d{1,2})?\s*周?\s*(?:[（(]?[单双]周?[）)]?)?$/;

function fromRows(school, rows, today) {
  const [header = [], ...body] = rows;
  const keys = header.map((h) => h.toLowerCase().replace(/[\s_-]/g, ''));
  const cols = Object.fromEntries(Object.entries(aliases).map(([k, names]) => [k, keys.findIndex((h) => names.includes(h))]));
  if (['name', 'day', 'start', 'end', 'weeks'].some((key) => cols[key] < 0)) {
    bad('需要课程名、星期、开始节次、结束节次和周次五个表头，请参照模板。');
  }
  const courses = body.map((row, i) => {
    const get = (key) => row[cols[key]] || '';
    const weekday = get('day').replace(/^(星期|周)/, '').replace('天', '日').toLowerCase();
    const day = /^[1-7]$/.test(weekday) ? Number(weekday)
      : /^[一二三四五六日]$/.test(weekday) ? '一二三四五六日'.indexOf(weekday) + 1
      : weekdays.findIndex((d) => d === weekday || d.slice(0, 3) === weekday) + 1;
    const startSection = Number(get('start')), endSection = Number(get('end'));
    const weeksText = get('weeks');
    const weeks = parseWeeks(weeksText);
    if (row.length !== header.length || !get('name') || !day || !/^\d{1,2}$/.test(get('start')) ||
        !/^\d{1,2}$/.test(get('end')) || startSection < 1 || endSection < startSection || endSection > 30 ||
        !weeks.length || weeksText.split(/[,，、;；]/).some((p) => !weekPart.test(p.trim()) || !parseWeeks(p).length)) {
      bad('第 ' + (i + 2) + ' 条记录的列数、课程名、星期、节次或周次有误，请核对模板。');
    }
    return {
      name: get('name'), day, startSection, endSection, weeks, weeksText, room: get('room'),
      teacher: get('teacher'), campus: get('campus'), note: get('note'),
    };
  });
  const data = build(school, termByDate(today), courses);
  return { data, warnings: ['学期按日期推测，请核对当前教学周。'], stats: { 课程数: data.courses.length } };
}

// 只扫描静态文本，不把来源 HTML 放进 DOM，不执行脚本或加载图片、框架。
const textOf = (html) => html.replace(/<br\s*\/?>/gi, '\n').replace(/<[^>]+>/g, '')
  .replace(/&nbsp;/g, ' ').replace(/&quot;/g, '"').replace(/&#39;/g, "'")
  .replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&').trim();

function selected(html, key) {
  for (const m of html.matchAll(/<select\b([^>]*)>(.*?)<\/select>/gis)) {
    if (!new RegExp('(?:name|id)\\s*=\\s*["\']' + key + '["\']', 'i').test(m[1])) continue;
    const option = [...m[2].matchAll(/<option\b([^>]*)>/gi)].find((o) => /\bselected\b/i.test(o[1]));
    return option && /value\s*=\s*["']([^"']+)["']/i.exec(option[1])?.[1];
  }
}

function qiangzhiRows(rows, html) {
  const result = { rows: [], termValue: selected(html, 'xnxq01id') };
  for (const cells of rows) {
    const texts = cells.map(textOf);
    if (!result.header && texts.filter((t) => /星期|^周[一二三四五六日天]/.test(t)).length >= 5) {
      result.header = texts;
      continue;
    }
    if (cells.length < 6) continue;
    const columns = cells.slice(1).map((cell) => {
      const blocks = [];
      for (const m of cell.matchAll(/<div\b[^>]*class=["']kbcontent["'][^>]*>(.*?)<\/div>/gis)) {
        for (const block of m[1].split(/-{5,}/)) {
          const fonts = {};
          for (const f of block.matchAll(/<font\b[^>]*title=["']([^"']+)["'][^>]*>(.*?)<\/font>/gis)) {
            if (/老师|教师|教室|地点|周次/.test(f[1])) fonts[f[1]] = textOf(f[2]);
          }
          const lines = textOf(block).split('\n').map((l) => l.trim()).filter(Boolean);
          if (lines.length) blocks.push({ lines, fonts });
        }
      }
      return blocks;
    });
    result.rows.push({ label: texts[0], cells: columns });
  }
  return result;
}

function parseHtml(school, source, today) {
  if (/<input\b[^>]*\btype\s*=\s*["']?password\b|<title\b[^>]*>[^<]*(?:登录|统一身份认证|sign in|log in|login)/i.test(source)) {
    bad('这是登录页面，请登录后打开个人课表，再保存 HTML。', 'LOGIN_PAGE');
  }
  const scripts = [...source.matchAll(/<script\b[^>]*>(.*?)<\/script>/gis)].map((m) => m[1]);
  const html = source.replace(/<(script|style|noscript|form-control)\b[^>]*>.*?<\/\1>/gis, '').replace(/<!--.*?-->/gs, '');
  const guess = termByDate(today);
  for (const script of scripts) {
    if (!script.includes('"kbList"')) continue;
    let obj;
    try { obj = JSON.parse(script.slice(script.indexOf('{'), script.lastIndexOf('}') + 1)); } catch { continue; }
    if (!Array.isArray(obj.kbList)) continue;
    const year = String(obj.xnm ?? selected(html, 'xnm') ?? guess.year);
    const code = String(obj.xqm ?? selected(html, 'xqm') ?? Object.keys(school.termCodes).find((k) => school.termCodes[k] === guess.index) ?? appCode(guess.index));
    if (!/^20\d{2}$/.test(year) || !/^[A-Za-z0-9_-]{1,24}$/.test(code)) bad('学期格式无效。');
    return parseZhengfang(school, { kbList: obj.kbList, xnm: year, xqm: code, rjc: obj.rjc, calendarText: textOf(html).replace(/\s/g, '') });
  }
  if (scripts.some((s) => /new\s+TaskActivity\s*\(/.test(s))) {
    const termText = textOf(html);
    const semesterId = /name=["']semester\.id["'][^>]*value=["'](\d+)["']/i.exec(html)?.[1];
    const times = termText.match(/\d{1,2}:\d{2}\s*[-~—–至]\s*\d{1,2}:\d{2}/g);
    return parseEams(school, { scripts: scripts.join('\n'), termText, semesterId, times }, today);
  }
  for (const table of html.matchAll(/<table\b[^>]*>(.*?)<\/table>/gis)) {
    const rows = [...table[1].matchAll(/<tr\b[^>]*>(.*?)<\/tr>/gis)].map((r) =>
      [...r[1].matchAll(/<t[hd]\b[^>]*>(.*?)<\/t[hd]>/gis)].map((cell) => cell[1]));
    if (/class=["']kbcontent["']/i.test(table[1])) return parseQiangzhi(school, qiangzhiRows(rows, html), today);
    const grid = rows.map((row) => row.map(textOf));
    if (grid[0]?.some((v) => aliases.name.includes(v.toLowerCase()))) return fromRows(school, grid, today);
  }
  bad('未找到静态课程数据。如果网页需要联网加载课表，请改用 CSV。', 'NO_TABLE');
}

export function parseLocal(school, input, today = new Date()) {
  if (!school || school.id === 'usst') bad('请使用多校版的本地课表入口。');
  if (input.length > MAX_FILE_BYTES || new TextEncoder().encode(input).length > MAX_FILE_BYTES) bad('文件过大，请选择 2 MB 以内的文件。');
  const text = input.replace(/^\uFEFF/, '').trim();
  if (!text || text.includes('\0')) bad('请选择非空的 UTF-8 文本文件。');
  if (text.startsWith('{') || text.startsWith('[')) {
    let payload;
    try { payload = JSON.parse(text); } catch { bad('未读到新 URP 课表 JSON，请核对文件。', 'NOT_JSON'); }
    const result = parseUrp(school, payload, today);
    result.data.source = 'JSON';
    return result;
  }
  const html = text.startsWith('<');
  const result = html ? parseHtml(school, text, today) : fromRows(school, csvRows(text.replace(/\r\n?/g, '\n')), today);
  result.data.source = html ? 'HTML' : 'CSV';
  return result;
}
