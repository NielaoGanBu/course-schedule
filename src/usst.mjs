// 上海理工：统一身份认证（ids6，金智 CAS）→ 正方教务 jwgl → 个人课表接口。

import { Session, UpstreamError } from './http.mjs';

const JWGL = 'https://jwgl.usst.edu.cn';
const SSO_ENTRY = `${JWGL}/sso/jziotlogin`;
const KB_API = `${JWGL}/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151`;

export class AuthError extends UpstreamError {
  constructor(message, code = 'BAD_CREDENTIALS') {
    super(message, { code, status: code === 'CAPTCHA_REQUIRED' ? 429 : 401 });
  }
}

function hiddenInputs(html) {
  const out = {};
  for (const m of html.matchAll(/<input[^>]*type="hidden"[^>]*>/gi)) {
    const name = m[0].match(/name="([^"]+)"/)?.[1];
    const value = m[0].match(/value="([^"]*)"/)?.[1] ?? '';
    if (name) out[name] = value;
  }
  return out;
}

function decodeEntities(s) {
  return s
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#(\d+);/g, (_, n) => String.fromCharCode(Number(n)))
    .replace(/&amp;/g, '&');
}

/** 登录失败时 ids6 会把错误渲染在 id="msg" 或可见的 .auth_error 里 */
function loginErrorMessage(html) {
  const byId = html.match(/<span[^>]*id="msg"[^>]*>([^<]*)<\/span>/i)?.[1];
  if (byId?.trim()) return decodeEntities(byId.trim());
  for (const m of html.matchAll(/<span([^>]*)class="auth_error"([^>]*)>([^<]*)<\/span>/gi)) {
    const attrs = m[1] + m[2];
    if (!/display:\s*none/i.test(attrs) && m[3].trim()) return decodeEntities(m[3].trim());
  }
  return null;
}

/**
 * 用统一身份认证账号登录，返回已经持有教务会话的 Session。
 * 密码只在这次请求里使用，不保存。
 */
export async function login(username, password) {
  if (!username || !password) throw new AuthError('请输入学号和密码', 'MISSING_CREDENTIALS');

  const s = new Session();
  // 1. 从教务入口出发，一路跳到 ids6 登录页（service 参数由学校的跳转链生成）
  const page = await s.request(SSO_ENTRY);
  const loginUrl = new URL(page.url);
  if (loginUrl.hostname !== 'ids6.usst.edu.cn' || !/casLoginForm/.test(page.text)) {
    throw new UpstreamError('没有跳转到统一身份认证页面，学校登录流程可能变了', { code: 'FLOW_CHANGED' });
  }

  // 2. 账号近期输错过密码时 ids6 会要求验证码，这种情况交给同学去官网登录一次
  const need = await s.request(
    new URL(`/authserver/needCaptcha.html?username=${encodeURIComponent(username)}&_=${Date.now()}`, loginUrl).toString(),
  );
  if (need.text.includes('true')) {
    throw new AuthError('这个账号现在需要验证码，请先在学校官网登录一次后再试', 'CAPTCHA_REQUIRED');
  }

  // 3. 提交表单
  const action = page.text.match(/<form[^>]*id="casLoginForm"[^>]*action="([^"]+)"/i)?.[1];
  if (!action) throw new UpstreamError('找不到登录表单', { code: 'FLOW_CHANGED' });
  const form = { ...hiddenInputs(page.text), username, password, rememberMe: 'on' };
  const after = await s.request(new URL(decodeEntities(action), loginUrl).toString(), { method: 'POST', form });

  s.loginChain = after.chain;
  s.loginLanding = after.text;
  const landed = new URL(after.url);
  if (landed.hostname === 'ids6.usst.edu.cn') {
    throw new AuthError(loginErrorMessage(after.text) || '登录失败，请检查学号和密码');
  }
  if (landed.hostname !== 'jwgl.usst.edu.cn' || /login_slogin/.test(landed.pathname)) {
    throw new UpstreamError('统一认证通过了，但没能进入教务系统', { code: 'JWGL_SSO_FAILED' });
  }
  return s;
}

/** 按日期推算默认学期：8 月到次年 1 月是第一学期（xqm=3），2 到 7 月是第二学期（xqm=12） */
export function defaultTerm(date = new Date()) {
  const y = date.getFullYear();
  const m = date.getMonth() + 1;
  if (m >= 8) return { xnm: String(y), xqm: '3' };
  if (m === 1) return { xnm: String(y - 1), xqm: '3' };
  return { xnm: String(y - 1), xqm: '12' };
}

const XQM_TO_NAME = { 3: '1', 12: '2', 16: '3' };

/** 节次时间表（各校区可能不同，xqh_id 取课表里的校区） */
export async function fetchPeriods(session, { xnm, xqm }, xqhId = '1') {
  const r = await session.request(`${JWGL}/jwglxt/kbcx/xskbcx_cxRjc.html?gnmkdm=N2151`, {
    method: 'POST',
    form: { xnm, xqm, xqh_id: xqhId },
    headers: { 'X-Requested-With': 'XMLHttpRequest' },
  });
  const list = JSON.parse(r.text);
  return list
    .map((x) => ({ n: Number(x.jcmc), start: String(x.qssj), end: String(x.jssj), part: String(x.rsdmc || '') }))
    .filter((p) => p.n > 0 && /^\d{2}:\d{2}$/.test(p.start) && /^\d{2}:\d{2}$/.test(p.end))
    .sort((a, b) => a.n - b.n);
}

/** 解析首页校历里的“2026-2027学年1学期(2026-09-07至2027-02-19)” */
export function parseCalendar(html) {
  const m = html.match(/(\d{4})-(\d{4})学年(\d)学期\((\d{4}-\d{2}-\d{2})至(\d{4}-\d{2}-\d{2})\)/);
  if (!m) return null;
  const xqm = Object.keys(XQM_TO_NAME).find((k) => XQM_TO_NAME[k] === m[3]);
  return { xnm: m[1], xqm, start: m[4], end: m[5] };
}

export async function fetchCalendar(session) {
  const r = await session.request(`${JWGL}/jwglxt/xtgl/index_cxAreaFive.html?localeKey=zh_CN&gnmkdm=index`);
  return parseCalendar(r.text);
}

function readItems(text) {
  const items = JSON.parse(text)?.items;
  if (!Array.isArray(items)) throw new UpstreamError('教务返回的数据不完整', { code: 'BAD_RESPONSE' });
  return items;
}

/** 考试安排（正方“考试信息查询”）；考试时间未公布时教务返回“未放开不可查” */
export async function fetchExams(session, { xnm, xqm }) {
  const r = await session.request(`${JWGL}/jwglxt/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105`, {
    method: 'POST',
    form: {
      xnm,
      xqm,
      ksmcdmb_id: '',
      kch: '',
      kc: '',
      ksrq: '',
      kkbm_id: '',
      _search: 'false',
      nd: String(Date.now()),
      'queryModel.showCount': '100',
      'queryModel.currentPage': '1',
      'queryModel.sortName': '',
      'queryModel.sortOrder': 'asc',
      time: '0',
    },
    headers: { 'X-Requested-With': 'XMLHttpRequest', Accept: 'application/json, text/javascript, */*' },
  });
  return readItems(r.text);
}

/** 成绩查询（正方“学生成绩查询”）；xnm/xqm 传空字符串即查历年全部学期 */
export async function fetchGrades(session, { xnm = '', xqm = '' } = {}) {
  const r = await session.request(`${JWGL}/jwglxt/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=N305005`, {
    method: 'POST',
    form: {
      xnm,
      xqm,
      _search: 'false',
      nd: String(Date.now()),
      'queryModel.showCount': '200',
      'queryModel.currentPage': '1',
      // 不能传 "xnm desc, xqm desc" 这类排序：教务会直接返回错误页而不是 JSON。排序交给 normalizeGrades。
      'queryModel.sortName': '',
      'queryModel.sortOrder': 'asc',
      time: '0',
    },
    headers: { 'X-Requested-With': 'XMLHttpRequest', Accept: 'application/json, text/javascript, */*' },
  });
  if (/login_slogin/.test(r.url)) throw new UpstreamError('教务会话失效', { code: 'JWGL_SESSION_LOST' });
  try {
    return readItems(r.text);
  } catch {
    throw new UpstreamError('教务返回的成绩不是 JSON', { code: 'BAD_RESPONSE' });
  }
}

/** 空闲教室查询（正方“空闲教室查询”）；week=1..20，day=1..7，sections=[1,2...] */
export async function fetchFreeRooms(session, { xnm, xqm, week, day, sections, xqhId = '1', building = '' }) {
  const zcd = 1 << (week - 1);
  const jcd = sections.reduce((mask, s) => mask | (1 << (s - 1)), 0);
  const r = await session.request(`${JWGL}/jwglxt/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155`, {
    method: 'POST',
    form: {
      fwzt: 'cx',
      xqh_id: xqhId,
      xnm,
      xqm,
      cdlb_id: '',
      cdejlb_id: '',
      qszws: '',
      jszws: '',
      cdmc: building,
      lh: '',
      jyfs: '0',
      cdjylx: '',
      zcd: String(zcd),
      xqj: String(day),
      jcd: String(jcd),
      _search: 'false',
      nd: String(Date.now()),
      'queryModel.showCount': '120',
      'queryModel.currentPage': '1',
      'queryModel.sortName': 'cdbh',
      'queryModel.sortOrder': 'asc',
      time: '0',
    },
    headers: { 'X-Requested-With': 'XMLHttpRequest', Accept: 'application/json, text/javascript, */*' },
  });
  if (/login_slogin/.test(r.url)) throw new UpstreamError('教务会话失效', { code: 'JWGL_SESSION_LOST' });
  try {
    return readItems(r.text);
  } catch {
    throw new UpstreamError('教务返回的空教室不是 JSON', { code: 'BAD_RESPONSE' });
  }
}

/**
 * 一次拿齐前端需要的：课表、节次时间、本学期起止日期、考试安排。
 * 节次、校历、考试拿不到时不影响课表，对应字段为 null。
 */
export async function fetchScheduleBundle(session, term = defaultTerm()) {
  const raw = await fetchRawSchedule(session, term);
  const ids = (raw.kbList || []).map((k) => String(k.xqh_id || '')).filter(Boolean);
  const xqhId = ids.sort((a, b) => ids.filter((v) => v === b).length - ids.filter((v) => v === a).length)[0] || '1';
  const [periods, calendar, exams] = await Promise.all([
    fetchPeriods(session, term, xqhId).catch(() => null),
    fetchCalendar(session).catch(() => null),
    fetchExams(session, term).catch(() => null),
  ]);
  const sameTerm = calendar && calendar.xnm === term.xnm && calendar.xqm === term.xqm;
  return { raw, periods, calendar: sameTerm ? { start: calendar.start, end: calendar.end } : null, exams };
}

/** 拉取原始课表 JSON（正方返回的格式） */
export async function fetchRawSchedule(session, { xnm, xqm } = defaultTerm()) {
  const r = await session.request(KB_API, {
    method: 'POST',
    form: { xnm, xqm, kzlx: 'ck', xsdm: '' },
    headers: { 'X-Requested-With': 'XMLHttpRequest', Accept: 'application/json, text/javascript, */*' },
  });
  if (/login_slogin/.test(r.url)) throw new UpstreamError('教务会话失效', { code: 'JWGL_SESSION_LOST' });
  try {
    const raw = JSON.parse(r.text);
    if (!Array.isArray(raw?.kbList)) throw new Error('missing kbList');
    return raw;
  } catch {
    const err = new UpstreamError('教务返回的课表格式异常', { code: 'BAD_RESPONSE' });
    err.detail = {
      url: r.url,
      status: r.res.status,
      chain: r.chain,
      body: r.text,
      loginChain: (session.loginChain || []).map((u) => new URL(u).origin + new URL(u).pathname),
      cookies: session.describeCookies(),
      landing: session.loginLanding,
    };
    throw err;
  }
}
