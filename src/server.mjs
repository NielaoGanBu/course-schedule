// 课表后端：POST /api/schedule { username, password, xnm?, xqm? } → 整理后的课表 JSON。
// 原则：密码只用于这一次登录，不落盘、不写日志；服务端不保留教务会话。

import http from 'node:http';
import { readFile, stat } from 'node:fs/promises';
import { extname, join, normalize as normalizePath } from 'node:path';
import { fileURLToPath } from 'node:url';
import { login, fetchScheduleBundle, fetchGrades, fetchFreeRooms, defaultTerm } from './usst.mjs';
import { normalizeSchedule, normalizeGrades, normalizeFreeRooms } from './normalize.mjs';
import { UpstreamError } from './http.mjs';

const PORT = Number(process.env.PORT || 8310);
const HOST = process.env.HOST || '127.0.0.1';
const MAX_CONCURRENT = Number(process.env.MAX_CONCURRENT || 3); // 同时向学校登录的人数
const PER_IP_PER_10MIN = Number(process.env.PER_IP_PER_10MIN || 5);
const CSP =
  "default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'";
const WEB_ROOT = fileURLToPath(new URL('../web/', import.meta.url));
const ANDROID_RELEASE = 'download/latest.json';

// ---- 限流 ----
const hits = new Map(); // ip -> [timestamps]
function allow(ip) {
  const now = Date.now();
  const list = (hits.get(ip) || []).filter((t) => now - t < 10 * 60 * 1000);
  if (list.length >= PER_IP_PER_10MIN) {
    hits.set(ip, list);
    return false;
  }
  list.push(now);
  hits.set(ip, list);
  return true;
}
setInterval(() => {
  const now = Date.now();
  for (const [ip, list] of hits) if (list.every((t) => now - t >= 10 * 60 * 1000)) hits.delete(ip);
}, 60 * 1000).unref();

let running = 0;

// 经 EdgeOne 回源时真实 IP 在 EO-Client-IP；本地开发直接用 socket 地址
function clientIp(req) {
  return String(req.headers['eo-client-ip'] || req.socket.remoteAddress || 'unknown');
}

function send(res, status, data) {
  const body = JSON.stringify(data);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
    'Content-Length': Buffer.byteLength(body),
  });
  res.end(body);
}

async function readJson(req, limit = 4096) {
  let size = 0;
  const chunks = [];
  for await (const chunk of req) {
    size += chunk.length;
    if (size > limit) throw Object.assign(new Error('请求太大'), { status: 413 });
    chunks.push(chunk);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}');
  } catch {
    throw Object.assign(new Error('请求格式不对'), { status: 400 });
  }
}

const TERM_RE = /^(20\d{2})$/;
const XQM = new Set(['3', '12', '16']);

async function handleSchedule(req, res) {
  const ip = clientIp(req);
  if (!allow(ip)) return send(res, 429, { error: 'RATE_LIMITED', message: '请求太频繁，请 10 分钟后再试' });
  if (running >= MAX_CONCURRENT) return send(res, 503, { error: 'BUSY', message: '查询的人有点多，请稍后再试' });

  let body;
  try {
    body = await readJson(req);
  } catch (err) {
    return send(res, err.status || 400, { error: 'BAD_REQUEST', message: err.message });
  }
  const username = String(body.username ?? '').trim();
  const password = String(body.password ?? '');
  const term = defaultTerm();
  if (body.xnm != null || body.xqm != null) {
    if (!TERM_RE.test(String(body.xnm)) || !XQM.has(String(body.xqm))) {
      return send(res, 400, { error: 'BAD_TERM', message: '学期参数不对' });
    }
    term.xnm = String(body.xnm);
    term.xqm = String(body.xqm);
  }
  if (!username || !password || username.length > 32 || password.length > 128) {
    return send(res, 400, { error: 'MISSING_CREDENTIALS', message: '请输入学号和密码' });
  }

  running++;
  const started = Date.now();
  try {
    const session = await login(username, password);
    const { raw, periods, calendar, exams } = await fetchScheduleBundle(session, term);
    const schedule = normalizeSchedule(raw, term, { periods, calendar, exams });
    console.log(`[schedule] ok courses=${schedule.courses.length} ms=${Date.now() - started}`);
    return send(res, 200, schedule);
  } catch (err) {
    const code = err instanceof UpstreamError ? err.code : 'INTERNAL';
    const status = err instanceof UpstreamError ? err.status : 500;
    // 只记录错误类型，不记录学号和密码
    console.log(`[schedule] fail code=${code} ms=${Date.now() - started}`);
    if (status === 500) console.error(err);
    return send(res, status, {
      error: code,
      message: status === 500 ? '服务器出错了，请稍后再试' : err.message,
    });
  } finally {
    running--;
  }
}

async function handleGrades(req, res) {
  const ip = clientIp(req);
  if (!allow(ip)) return send(res, 429, { error: 'RATE_LIMITED', message: '请求太频繁，请 10 分钟后再试' });
  if (running >= MAX_CONCURRENT) return send(res, 503, { error: 'BUSY', message: '查询的人有点多，请稍后再试' });

  let body;
  try {
    body = await readJson(req);
  } catch (err) {
    return send(res, err.status || 400, { error: 'BAD_REQUEST', message: err.message });
  }
  const username = String(body.username ?? '').trim();
  const password = String(body.password ?? '');
  if (!username || !password || username.length > 32 || password.length > 128) {
    return send(res, 400, { error: 'MISSING_CREDENTIALS', message: '请输入学号和密码' });
  }
  const xnm = body.xnm ? String(body.xnm) : '';
  const xqm = body.xqm ? String(body.xqm) : '';
  if ((xnm && !TERM_RE.test(xnm)) || (xqm && !XQM.has(xqm))) {
    return send(res, 400, { error: 'BAD_TERM', message: '学期参数不对' });
  }

  running++;
  const started = Date.now();
  try {
    const session = await login(username, password);
    const raw = await fetchGrades(session, { xnm, xqm });
    const grades = normalizeGrades(raw);
    console.log(`[grades] ok count=${grades.items.length} ms=${Date.now() - started}`);
    return send(res, 200, grades);
  } catch (err) {
    const code = err instanceof UpstreamError ? err.code : 'INTERNAL';
    const status = err instanceof UpstreamError ? err.status : 500;
    console.log(`[grades] fail code=${code} ms=${Date.now() - started}`);
    if (status === 500) console.error(err);
    return send(res, status, {
      error: code,
      message: status === 500 ? '服务器出错了，请稍后再试' : err.message,
    });
  } finally {
    running--;
  }
}

async function handleFreeRooms(req, res) {
  const ip = clientIp(req);
  if (!allow(ip)) return send(res, 429, { error: 'RATE_LIMITED', message: '请求太频繁，请 10 分钟后再试' });
  if (running >= MAX_CONCURRENT) return send(res, 503, { error: 'BUSY', message: '查询的人有点多，请稍后再试' });

  let body;
  try {
    body = await readJson(req);
  } catch (err) {
    return send(res, err.status || 400, { error: 'BAD_REQUEST', message: err.message });
  }
  const username = String(body.username ?? '').trim();
  const password = String(body.password ?? '');
  if (!username || !password || username.length > 32 || password.length > 128) {
    return send(res, 400, { error: 'MISSING_CREDENTIALS', message: '请输入学号和密码' });
  }
  const week = Number(body.week);
  const day = Number(body.day);
  const sections = Array.isArray(body.sections) ? body.sections.map(Number).filter((n) => n >= 1 && n <= 16) : [];
  if (!(week >= 1 && week <= 25) || !(day >= 1 && day <= 7) || sections.length === 0) {
    return send(res, 400, { error: 'BAD_QUERY', message: '周次、星期或节次参数不对' });
  }
  const term = defaultTerm();
  if (body.xnm && TERM_RE.test(String(body.xnm))) term.xnm = String(body.xnm);
  if (body.xqm && XQM.has(String(body.xqm))) term.xqm = String(body.xqm);
  const xqhId = String(body.campus ?? '1').trim().slice(0, 8) || '1';
  const building = String(body.building ?? '').trim().slice(0, 24);

  running++;
  const started = Date.now();
  try {
    const session = await login(username, password);
    const raw = await fetchFreeRooms(session, { ...term, week, day, sections, xqhId, building });
    const result = normalizeFreeRooms(raw);
    console.log(`[free-rooms] ok count=${result.rooms.length} ms=${Date.now() - started}`);
    return send(res, 200, result);
  } catch (err) {
    const code = err instanceof UpstreamError ? err.code : 'INTERNAL';
    const status = err instanceof UpstreamError ? err.status : 500;
    console.log(`[free-rooms] fail code=${code} ms=${Date.now() - started}`);
    if (status === 500) console.error(err);
    return send(res, status, {
      error: code,
      message: status === 500 ? '服务器出错了，请稍后再试' : err.message,
    });
  } finally {
    running--;
  }
}

const DEMO_GRADES = normalizeGrades([
  { xnm: '2026', xqm: '3', xqmmc: '1', kch: 'PHY201', kcmc: '大学物理A(2)', xf: '4.0', cj: '92', jd: '4.00', kcxzmc: '必修课', ksxz: '正常考试' },
  { xnm: '2026', xqm: '3', xqmmc: '1', kch: 'MAT205', kcmc: '概率论与数理统计B', xf: '3.0', cj: '88', jd: '3.50', kcxzmc: '必修课', ksxz: '正常考试' },
  { xnm: '2026', xqm: '3', xqmmc: '1', kch: 'OPT201', kcmc: '工程光学基础1', xf: '3.5', cj: '94', jd: '4.00', kcxzmc: '专业必修', ksxz: '正常考试' },
  { xnm: '2025', xqm: '12', xqmmc: '2', kch: 'MAT102', kcmc: '高等数学A(2)', xf: '5.5', cj: '86', jd: '3.50', kcxzmc: '必修课', ksxz: '正常考试' },
  { xnm: '2025', xqm: '12', xqmmc: '2', kch: 'ENG102', kcmc: '大学英语(2)', xf: '3.0', cj: '83', jd: '3.00', kcxzmc: '必修课', ksxz: '正常考试' },
  { xnm: '2025', xqm: '12', xqmmc: '2', kch: 'CS104', kcmc: 'C语言程序设计', xf: '3.0', cj: '95', jd: '4.50', kcxzmc: '必修课', ksxz: '正常考试' },
]);

const DEMO_FREE_ROOMS = normalizeFreeRooms([
  { cdmc: '一教204', lhmc: '一教', xqmc: '军工路校区', zws: '96', cdlbmc: '多媒体教室' },
  { cdmc: '一教312', lhmc: '一教', xqmc: '军工路校区', zws: '120', cdlbmc: '多媒体教室' },
  { cdmc: '二教108', lhmc: '二教', xqmc: '军工路校区', zws: '72', cdlbmc: '普通教室' },
  { cdmc: '三教205', lhmc: '三教', xqmc: '军工路校区', zws: '108', cdlbmc: '多媒体教室' },
  { cdmc: '三教408', lhmc: '三教', xqmc: '军工路校区', zws: '84', cdlbmc: '多媒体教室' },
  { cdmc: '四教301', lhmc: '四教', xqmc: '军工路校区', zws: '140', cdlbmc: '阶梯教室' },
  { cdmc: '综合楼B区204', lhmc: '综合楼B区', xqmc: '军工路校区', zws: '90', cdlbmc: '智慧教室' },
  { cdmc: '综合楼D区105', lhmc: '综合楼D区', xqmc: '军工路校区', zws: '150', cdlbmc: '多媒体教室' },
]);

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.csv': 'text/csv; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
  '.webmanifest': 'application/manifest+json',
  '.apk': 'application/vnd.android.package-archive',
};

async function redirectToAndroidRelease(res) {
  try {
    const { versionName } = JSON.parse(await readFile(join(WEB_ROOT, ANDROID_RELEASE), 'utf8'));
    if (typeof versionName !== 'string' || !/^[0-9]+(?:\.[0-9]+){1,3}$/.test(versionName)) throw new Error('Invalid Android release');
    res.writeHead(302, {
      'Location': `/download/usst-kb-${versionName}.apk`,
      'Cache-Control': 'no-store',
    });
    res.end();
  } catch {
    send(res, 503, { error: 'ANDROID_RELEASE_UNAVAILABLE' });
  }
}

async function serveStatic(req, res) {
  const path = decodeURIComponent(new URL(req.url, 'http://x').pathname);
  // 以 / 结尾的目录（如分享页 /s/）取其中的 index.html
  const rel = normalizePath(path.endsWith('/') ? `${path}index.html` : path).replace(/^([/\\])+/, '');
  if (rel.startsWith('..')) return send(res, 404, { error: 'NOT_FOUND' });
  try {
    const data = await readFile(join(WEB_ROOT, rel));
    const headers = {
      'Content-Type': MIME[extname(rel)] || 'application/octet-stream',
      'Cache-Control': rel === ANDROID_RELEASE ? 'no-store' : 'no-cache',
      // 和线上 OpenResty 加的同一条 CSP，本地开发时就能发现被它挡掉的写法
      'Content-Security-Policy': CSP,
    };
    // 安卓安装包：保存成“上理课表.apk”，不在浏览器里打开
    if (extname(rel) === '.apk') {
      headers['Content-Disposition'] = `attachment; filename="usst-kb.apk"; filename*=UTF-8''${encodeURIComponent('上理课表.apk')}`;
    }
    res.writeHead(200, headers);
    res.end(req.method === 'HEAD' ? undefined : data);
  } catch {
    // 少写了结尾斜杠的目录（如 /multi）：有 index.html 就跳到 /multi/，页面里的相对路径才对
    if (!path.endsWith('/') && rel && (await isFile(join(WEB_ROOT, rel, 'index.html')))) {
      // 用整理过的 rel 拼地址，不用原始 path：避免 //evil.com 这类地址变成跳去别的站
      const { search } = new URL(req.url, 'http://x');
      const location = '/' + rel.split(/[/\\]+/).map(encodeURIComponent).join('/') + '/' + search;
      res.writeHead(301, { Location: location, 'Cache-Control': 'no-cache' });
      return res.end();
    }
    send(res, 404, { error: 'NOT_FOUND' });
  }
}

async function isFile(file) {
  try {
    return (await stat(file)).isFile();
  } catch {
    return false;
  }
}

export const server = http.createServer(async (req, res) => {
  const { pathname } = new URL(req.url, 'http://x');
  if (pathname === '/api/health') return send(res, 200, { ok: true });
  // 本地开发用：DEMO=1 时把 data/schedule.json 当作已登录的数据，生产环境不开
  if (pathname === '/api/demo' && process.env.DEMO === '1') {
    try {
      return send(res, 200, JSON.parse(await readFile(new URL('../data/schedule.json', import.meta.url), 'utf8')));
    } catch {
      return send(res, 404, { error: 'NO_DEMO', message: '先运行 npm run fetch 生成 data/schedule.json' });
    }
  }
  if (pathname === '/api/demo-grades' && process.env.DEMO === '1') return send(res, 200, DEMO_GRADES);
  if (pathname === '/api/demo-free-rooms' && process.env.DEMO === '1') return send(res, 200, DEMO_FREE_ROOMS);
  if (pathname === '/api/schedule') {
    if (req.method !== 'POST') return send(res, 405, { error: 'METHOD_NOT_ALLOWED' });
    return handleSchedule(req, res);
  }
  if (pathname === '/api/grades') {
    if (req.method !== 'POST') return send(res, 405, { error: 'METHOD_NOT_ALLOWED' });
    return handleGrades(req, res);
  }
  if (pathname === '/api/free-rooms') {
    if (req.method !== 'POST') return send(res, 405, { error: 'METHOD_NOT_ALLOWED' });
    return handleFreeRooms(req, res);
  }
  if (pathname === '/download/android' && (req.method === 'GET' || req.method === 'HEAD')) {
    return redirectToAndroidRelease(res);
  }
  if (req.method === 'GET' || req.method === 'HEAD') return serveStatic(req, res);
  send(res, 404, { error: 'NOT_FOUND' });
});

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  server.listen(PORT, HOST, () => console.log(`course-schedule listening on http://${HOST}:${PORT}`));
}
