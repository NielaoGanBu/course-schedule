// 多校测试网页（web/multi/）的解析与脱敏。全部离线，样例是照各教务系统的返回格式手写的。
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import {
  schoolById, parsePayload, readPayload, ParseError, PAYLOAD_TAG, applyWeek, weekOf, guessWeek,
  redactText, redactUrl, naturalWeek, XJTLU_CALENDARS, beijingMinutes,
} from '../web/multi/parsers.mjs';

const payload = (sys, extra) => ({ tag: PAYLOAD_TAG, v: 1, sys, steps: [], ...extra });

test('正方：kbList、作息时间、校历和上大学期代码', () => {
  const r = parsePayload(schoolById('shu'), payload('zhengfang', {
    xnm: '2025', xqm: '16',
    kbList: [
      { kcmc: '高等数学A', xm: '张老师', cdmc: 'A101', xqmc: '宝山', xqj: '1', jcs: '1-2', zcd: '1-16周', kch_id: 'M01' },
      { kcmc: '大学英语', xm: '李老师', cdmc: 'B202', xqj: '3', jcs: '5-6', zcd: '1-8周(单)' },
      { kcmc: '坏记录', xqj: '9', jcs: '1-2', zcd: '1周' },
    ],
    sjkList: ['军训 1-2周'],
    rjc: [{ jcmc: '1', qssj: '08:00', jssj: '08:45', rsdmc: '上午' }, { jcmc: '2', qssj: '08:55', jssj: '09:40' }],
    calendarText: '2025-2026学年2学期(2026-03-02至2026-07-05)',
  }));
  assert.equal(r.data.courses.length, 2);
  assert.deepEqual(r.data.term, { xnm: '2025', xqm: '12' });
  assert.deepEqual(r.data.calendar, { start: '2026-03-02', end: '2026-07-05' });
  assert.deepEqual(r.data.courses[1].weeks, [1, 3, 5, 7]);
  assert.equal(r.data.periods[0].start, '08:00');
  assert.deepEqual(r.data.extra, ['军训 1-2周']);
  assert.ok(r.warnings.some((w) => w.includes('跳过')));
});

test('浙商大：书签只提取课表字段和校历，按当前学期导入', async () => {
  const school = schoolById('zjgsu');
  assert.equal(school.sys, 'zhengfang');
  assert.equal(school.entry.split('?')[0], 'https://jwxt.zjgsu.edu.cn/jwglxt/xtgl/login_slogin.html');
  const responses = [
    '',
    JSON.stringify({ kbList: [{ xh: 'fixture-student', kcmc: '程序设计', xm: null, jsxm: '陈老师', xqmc: '下沙校区', xqj: '1', jc: '1-2节', zcd: '1–6周(单)、8周' }] }),
    '[]',
    'fixture-student 2026-2027学年1学期(2026-09-14至2027-01-15) <span>2026—2027学年</span>&nbsp;第二学期（2027-02-22 ～ 2027-07-02）',
  ];
  const location = new URL('/jwglxt/xtgl/index_initMenu.html', school.entry);
  const textarea = { style: {} };
  const document = {
    documentElement: { outerHTML: '' }, body: { appendChild() {} }, getElementById: () => null,
    createElement: (tag) => tag === 'textarea' ? textarea : { style: {}, appendChild() {} },
  };
  class DOMParser {
    parseFromString() {
      return { querySelector: (selector) => ({ querySelector: () => ({ value: selector.includes('xnm') ? '2026' : '12' }) }) };
    }
  }
  const src = readFileSync(new URL('../web/multi/grab.js', import.meta.url), 'utf8');
  const requests = [];
  vm.runInNewContext(src, {
    window: { document, frames: [] }, document, location, DOMParser,
    fetch: async (url, { method = 'GET', body }) => {
      requests.push({ url, method, params: Object.fromEntries(new URLSearchParams(body)) });
      return { ok: true, status: 200, text: async () => responses.shift() };
    },
  });
  await new Promise((resolve) => setImmediate(resolve));
  const base = 'https://jwxt.zjgsu.edu.cn/jwglxt';
  assert.deepEqual(requests, [
    { url: `${base}/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default`, method: 'GET', params: {} },
    { url: `${base}/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151`, method: 'POST', params: { xnm: '2026', xqm: '12', kzlx: 'ck', xsdm: '' } },
    { url: `${base}/kbcx/xskbcx_cxRjc.html?gnmkdm=N2151`, method: 'POST', params: { xnm: '2026', xqm: '12', xqh_id: '1' } },
    { url: `${base}/xtgl/index_cxAreaFive.html?localeKey=zh_CN&gnmkdm=index`, method: 'GET', params: {} },
  ]);
  assert.ok(!textarea.value.includes('fixture-student'));
  const { data } = parsePayload(school, readPayload(textarea.value));
  assert.equal(data.school, 'zjgsu');
  assert.deepEqual(data.term, { xnm: '2026', xqm: '12' });
  assert.deepEqual(data.calendar, { start: '2027-02-22', end: '2027-07-02' });
  assert.equal(data.courses[0].teacher, '陈老师');
  assert.equal(data.courses[0].campus, '下沙校区');
  assert.deepEqual(data.courses[0].weeks, [1, 3, 5, 8]);
});

test('树维：页面里活着的 table0', () => {
  const r = parsePayload(schoolById('shnu'), payload('eams', {
    termText: '2025-2026学年 第二学期',
    times: ['08:00-08:45', '08:50-09:35', '09:55-10:40', '10:45-11:30'],
    live: { unitCount: 4, cells: [
      { i: 0, acts: [{ courseName: '线性代数(MATH1001)', teacherName: '王', roomName: '东部 1-101', vaildWeeks: '0111100000000000000' }] },
      { i: 1, acts: [{ courseName: '线性代数(MATH1001)', teacherName: '王', roomName: '东部 1-101', vaildWeeks: '0111100000000000000' }] },
      { i: 6, acts: [{ courseName: '体育', teacherName: '赵', roomName: '操场', vaildWeeks: '01010' }] },
    ] },
  }));
  const la = r.data.courses.find((c) => c.name === '线性代数');
  assert.equal(la.code, 'MATH1001');
  assert.deepEqual([la.day, la.startSection, la.endSection], [1, 1, 2]);
  assert.deepEqual(la.weeks, [1, 2, 3, 4]);
  const pe = r.data.courses.find((c) => c.name === '体育');
  assert.deepEqual([pe.day, pe.startSection], [2, 3]);
  assert.deepEqual(r.data.term, { xnm: '2025', xqm: '12' });
  assert.equal(r.data.periods.length, 4);
});

test('树维：TaskActivity 脚本', () => {
  const scripts = `var unitCount = 12;
    var actTeachers = [{id:1,name:"陈老师",lab:false}];
    activity = new TaskActivity(actTeacherId.join(','),actTeacherName.join(','),"41(ECON2001.01)","微观经济学(ECON2001.01)","1","第一教学楼201","01111111111111110000000000000000000000000000000000000",null,null,assistantName,"","");
    index =2*unitCount+2;
    table0.activities[index][table0.activities[index].length]=activity;
    index =2*unitCount+3;
    table0.activities[index][table0.activities[index].length]=activity;`;
  const r = parsePayload(schoolById('shmtu'), payload('eams', { scripts, termText: '2025-2026学年1学期' }));
  assert.equal(r.data.courses.length, 1);
  const c = r.data.courses[0];
  assert.equal(c.name, '微观经济学');
  assert.equal(c.room, '第一教学楼201');
  assert.deepEqual([c.day, c.startSection, c.endSection], [3, 3, 4]);
  assert.equal(c.weeks.length, 15);
});

test('强智：表格行、font 标题和节次', () => {
  const r = parsePayload(schoolById('ecust'), payload('qiangzhi', {
    termValue: '2025-2026-1',
    header: ['', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六', '星期日'],
    rows: [
      { label: '第一大节 (01,02小节) 08:00-09:40', cells: [[{ lines: ['大学物理', '刘老师', '1-16(周)[01-02节]', '奉贤 一教101'], fonts: { 老师: '刘老师', '周次(节次)': '1-16(周)[01-02节]', 教室: '奉贤 一教101' } }], [], [], [], [], [], []] },
      { label: '第二大节 (03,04小节) 10:00-11:40', cells: [[], [{ lines: ['程序设计', '孙老师', '2-10(双周)', '机房'] }], [], [], [], [], []] },
      { label: '第三大节 (05,06小节) 13:30-15:10', cells: [[], [], [], [], [], [], []] },
      { label: '第四大节 (07,08小节) 15:20-17:00', cells: [[], [], [], [], [], [], []] },
    ],
  }));
  assert.equal(r.data.courses.length, 2);
  const phy = r.data.courses[0];
  assert.deepEqual([phy.day, phy.startSection, phy.endSection, phy.room, phy.teacher], [1, 1, 2, '奉贤 一教101', '刘老师']);
  const prog = r.data.courses[1];
  assert.deepEqual([prog.day, prog.startSection, prog.endSection], [2, 3, 4]);
  assert.deepEqual(prog.weeks, [2, 4, 6, 8, 10]);
  assert.deepEqual(r.data.term, { xnm: '2025', xqm: '3' });
  assert.equal(r.data.periods.length, 8);
});

test('西浦：UTC 时间、自然周换算、校区', () => {
  const today = new Date(2025, 9, 20); // 2025-10-20
  const r = parsePayload(schoolById('xjtlu'), payload('timetableplus', {
    activities: [
      { moduleId: 'CPT101', activityType: 'Lecture', location: 'SIP-SA101', staff: 'Alice, Bob', scheduledDay: 0, startTime: '2000-01-01T01:00:00Z', endTime: '2000-01-01T02:50:00Z', weekPattern: '1-13' },
      { moduleId: 'MTH013', activityType: 'Tutorial', location: 'TC-B201', staff: 'Carol', scheduledDay: 2, startTime: '2000-01-01T06:00:00Z', endTime: '2000-01-01T06:50:00Z', weekPattern: '3-5' },
    ],
  }), today);
  assert.equal(r.data.courses.length, 2);
  const lec = r.data.courses.find((c) => c.code === 'CPT101');
  assert.deepEqual([lec.day, lec.startSection, lec.endSection, lec.campus, lec.room, lec.teacher], [1, 1, 2, '独墅湖校区', 'SA101', 'Alice、Bob']);
  assert.equal(lec.weeks.length, 13);
  assert.ok(!lec.weeks.includes(4));
  const tut = r.data.courses.find((c) => c.code === 'MTH013');
  assert.deepEqual(tut.weeks, [3, 5, 6]);
  assert.equal(tut.campus, '太仓校区');
  assert.equal(r.data.periods[0].start, '09:00');
  assert.equal(r.data.periods[0].end, '09:50');
  assert.equal(r.data.calendar.start, '2025-09-08');
  assert.equal(naturalWeek(XJTLU_CALENDARS[0], 13), 14);
  assert.equal(beijingMinutes('2000-01-01T23:30:00Z'), 7 * 60 + 30);
});

test('readPayload：JSON、带 #import= 的网址、书签报错、乱贴', () => {
  const p = payload('eams', { live: { unitCount: 1, cells: [] } });
  assert.equal(readPayload(`前面的字 ${JSON.stringify(p)} 后面的字`).sys, 'eams');
  assert.equal(readPayload(`https://kb.example/multi/#import=${encodeURIComponent(JSON.stringify(p))}`).sys, 'eams');
  assert.throws(() => readPayload(JSON.stringify({ ...p, error: '没登录' })), (e) => e instanceof ParseError && e.code === 'GRAB_FAILED');
  assert.throws(() => readPayload('你好'), (e) => e.code === 'NOT_PAYLOAD');
  assert.throws(() => readPayload('{"tag":"kb-multi-payload",'), (e) => e.code === 'NOT_PAYLOAD' || e.code === 'BAD_JSON');
  assert.throws(() => parsePayload(schoolById('shu'), payload('nope', {})), (e) => e.code === 'UNKNOWN_SYS');
});

test('第几周：applyWeek 倒推开学周一', () => {
  const data = { term: { xnm: '2025', xqm: '3' }, courses: [{ weeks: [1, 18] }] };
  const today = new Date(2025, 9, 15); // 周三
  const fixed = applyWeek(data, today, 7);
  assert.equal(weekOf(fixed.calendar.start, today), 7);
  assert.equal(new Date(`${fixed.calendar.start}T00:00:00Z`).getUTCDay(), 1);
  assert.equal(guessWeek(fixed, today), 7);
});

test('诊断脱敏：学号、西浦 hash、密码和长令牌都不留', () => {
  const hash = 'a'.repeat(16) + '0123456789abcdef'.repeat(3);
  const s = redactText(`学号 2235123456 password=hunter2 https://timetableplus.xjtlu.edu.cn/pt/#/${hash} token: abc.def ${hash}`);
  assert.ok(!s.includes('2235123456'));
  assert.ok(s.includes('22******56'));
  assert.ok(!s.includes('hunter2'));
  assert.ok(!s.includes('abc.def'));
  assert.ok(!/[0-9a-f]{32,}/i.test(s));
  assert.equal(redactUrl('https://x.edu.cn/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151&su=2235123456'), 'https://x.edu.cn/jwglxt/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151&su=…');
});

test('书签：压成一行后语法正确，不把 hash 写进复制的数据', () => {
  const src = readFileSync(new URL('../web/multi/grab.js', import.meta.url), 'utf8');
  assert.ok(src.includes("'__KB_MULTI_PAGE__'"));
  // 和测试页 multi.mjs 一样的压缩方式：去掉整行注释，按换行拼起来
  const code = src.split('\n').map((l) => l.trim()).filter((l) => l && !l.startsWith('//')).join('\n')
    .replace('__KB_MULTI_PAGE__', 'https://kb.example/multi/');
  assert.doesNotThrow(() => new vm.Script(code));
  // 行尾注释在压缩后会吞掉下一行之外的代码吗？换行还在，所以不会；但不能有 /* */ 跨行注释
  assert.ok(!/\/\*/.test(code));
  // 复制出去的 out 里不应出现 hash 字段
  assert.ok(!/out\.hash\s*=/.test(src));
});

test('同校导入标识独立、短学期原码和非连续节次保留，空课表拒绝保存', () => {
  const school = schoolById('custom-zf');
  const kbList = [{ kcmc: '数学', xqj: '1', jcs: '1-2、5-6', zcd: '1-8周(双)' }];
  const parse = (xqm) => parsePayload(school, payload('zhengfang', { kbList, xnm: '2026', xqm })).data;
  const first = parse('S1');
  assert.notEqual(first.scheduleId, parse('S1').scheduleId);
  assert.equal(first.rawTermCode, 'S1');
  assert.equal(parse('S2').rawTermCode, 'S2');
  assert.equal(first.periodSource, 'unconfirmed');
  assert.deepEqual(first.courses.map((c) => [c.startSection, c.endSection]), [[1, 2], [5, 6]]);
  assert.deepEqual(first.courses[1].weeks, [2, 4, 6, 8]);
  assert.throws(() => parsePayload(school, payload('zhengfang', { kbList: [] })), { code: 'EMPTY' });
});

test('西浦按小时排版保留非整点真实时刻和跳过国庆的教学周', () => {
  const activities = [{ scheduledDay: 0, moduleId: 'ABC', startTime: '09:15', endTime: '10:35', weekPattern: '4' }];
  const { data } = parsePayload(schoolById('xjtlu'), payload('timetableplus', { activities }), new Date(2026, 8, 14));
  assert.deepEqual(data.courses[0].weeks, [5]);
  assert.equal(data.courses[0].startTime, '09:15');
  assert.equal(data.courses[0].endTime, '10:35');
  assert.equal(data.periodSource, 'school');
});

function capturePage({ android, login }) {
  const src = readFileSync(new URL('../web/multi/grab.js', import.meta.url), 'utf8');
  const textarea = { style: {} };
  const location = new URL('https://course.example.edu.cn/private-name/home.action?ticket=SECRET#SECRET');
  const document = {
    get documentElement() { throw new Error('不应读取整页'); },
    body: { innerText: 'SECRET 2026-2027学年第1学期', appendChild() {} },
    scripts: [{ textContent: `var password="SECRET";var unitCount=12;
      var actTeachers=[{name:"王老师",id:"SECRET"}];
      var act=new TaskActivity("SECRET",actTeacherName.join(','),"SECRET","数学","SECRET","A101","011111111110", "SECRET");
      index=2*unitCount+2;index=2*unitCount+4;
      var account="SECRET";` }],
    querySelector: (s) => s.includes('password') ? login : s.includes('semester.id') ? { value: '245' } : null,
    getElementById: () => null,
    createElement: (tag) => tag === 'textarea' ? textarea : { style: {}, appendChild() {} },
  };
  const result = vm.runInNewContext(android ? src.replace('__KB_MODE__', 'android') : src, {
    window: { document, frames: [] }, document, location,
  });
  const raw = android ? result : textarea.value;
  assert.doesNotMatch(raw, /SECRET|TaskActivity|ticket|private-name|password|scripts|outerHTML/);
  return JSON.parse(raw);
}

for (const android of [false, true]) {
  test((android ? 'Android' : '书签') + ' 在来源页解析树维，只带回课程字段，登录页不采集', () => {
    const page = capturePage({ android, login: false });
    assert.equal(page.live.cells.length, 2);
    assert.equal(page.live.cells[0].acts[0].teacherName, '王老师');
    assert.equal(page.semesterId, '245');
    const { data } = parsePayload(schoolById('shnu'), { ...page, sys: 'eams' });
    assert.equal(data.rawTermCode, '245');
    assert.deepEqual(data.courses.map((c) => c.startSection), [3, 5]);
    assert.ok(!capturePage({ android, login: true }).live);
  });
}

const urpFixture = (file) => JSON.parse(readFileSync(new URL('./fixtures/multi-school/' + file, import.meta.url), 'utf8'));

test('新 URP 拒绝空结果与异常节次，仅将跳过数量写入警告', () => {
  const school = schoolById('custom-urp');
  const parse = (raw) => parsePayload(school, payload('urp', raw));
  assert.match(JSON.stringify(urpFixture('urp.json')), /fixture-student/);
  const result = parse(urpFixture('urp.json'));
  assert.equal(result.stats.跳过, 3);
  assert.match(result.warnings.join(), /已跳过 3/);
  assert.doesNotMatch(JSON.stringify(result), /fixture-student|studentName|studentNumber/);
  for (const raw of [{}, { dateList: [] }, { xkxx: null }, { selectCourseList: [null, {}] }]) {
    assert.throws(() => parse(raw), { code: 'EMPTY' });
  }
  for (const [key, value] of [
    ['classDay', 0], ['classDay', 8], ['classSessions', 0], ['classSessions', '1.5'],
    ['continuingSession', 0], ['continuingSession', -1], ['continuingSession', 23],
    ['continuingSession', null], ['classWeek', '0000'], ['classWeek', null], ['courseName', null],
  ]) {
    const sample = urpFixture('urp-direct.json');
    sample.selectCourseList[0][key] = value;
    assert.throws(() => parse(sample), { code: 'EMPTY' });
  }
});

async function captureUrp({ native = false, file = 'urp.json', pre = false, login = false, responseOk = true, menu = false }) {
  const src = readFileSync(new URL('../web/multi/grab.js', import.meta.url), 'utf8');
  const location = new URL('https://example.edu.cn/portal/student/courseSelect/thisSemesterCurriculum/index?ticket=fixture-student');
  const link = new URL(location);
  if (menu) location.pathname = '/portal/index';
  const requests = [];
  const textarea = { style: {} };
  const sample = urpFixture(file);
  const document = {
    get documentElement() { throw new Error('不应读取整页'); },
    body: { appendChild() {} }, getElementById: () => null,
    querySelector: (selector) => {
      if (selector.includes('password')) return login;
      if (menu && selector.startsWith('a[href')) return link;
      if (selector === 'pre' && pre) return { textContent: JSON.stringify(sample) };
      return null;
    },
    createElement: (tag) => tag === 'textarea' ? textarea : { style: {}, appendChild() {} },
  };
  const value = await vm.runInNewContext(native ? src.replace('__KB_MODE__', 'android') : src, {
    window: { document, frames: [], location }, document, location, URL,
    fetch: async (url, options) => {
      requests.push({ url, options });
      return { ok: responseOk, json: async () => sample };
    },
  });
  const raw = native ? value : textarea.value;
  assert.doesNotMatch(raw, /fixture-student|studentName|studentNumber|ticket|https?:|password/);
  return { requests, data: JSON.parse(raw) };
}

test('新 URP 书签只请求同源标准课表接口，登录页与接口失败不导出个人内容', async () => {
  const { requests, data } = await captureUrp({});
  assert.equal(requests.length, 1);
  assert.equal(requests[0].url, 'https://example.edu.cn/portal/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/curr/callback');
  assert.equal(requests[0].options.mode, 'same-origin');
  assert.equal(requests[0].options.redirect, 'error');
  assert.equal(requests[0].options.referrerPolicy, 'no-referrer');
  assert.equal(data.sys, 'urp');
  const result = parsePayload(schoolById('custom-urp'), readPayload(JSON.stringify(data)));
  assert.equal(result.data.courses.length, 2);
  assert.equal(result.data.rawTermCode, '2025-2026-2');
  assert.equal((await captureUrp({ menu: true })).requests[0].url, requests[0].url);
  assert.equal((await captureUrp({ login: true })).requests.length, 0);
  assert.ok((await captureUrp({ responseOk: false })).data.error);
});

for (const native of [true, false]) {
  test((native ? 'Android' : '书签') + ' 读取已打开的新 URP JSON，只返回白名单字段且不发请求', async () => {
    for (const file of ['urp.json', 'urp-xkxx.json', 'urp-direct.json']) {
      const { requests, data } = await captureUrp({ file, native, pre: true });
      assert.equal(requests.length, 0);
      const school = schoolById('custom-urp');
      const parsed = parsePayload(school, { ...data, sys: 'urp' }).data;
      assert.deepEqual(parsed.courses, parsePayload(school, payload('urp', urpFixture(file))).data.courses);
    }
    const login = await captureUrp({ native, login: true, pre: true });
    assert.equal(login.requests.length, 0);
    assert.ok(!login.data.selectCourseList);
  });
}

test('上海大学书签在空春季保留选择器，原会话切回秋季，复制结果只含白名单字段', async () => {
  const src = readFileSync(new URL('../web/multi/grab.js', import.meta.url), 'utf8');
  const location = new URL('https://jwxt.shu.edu.cn/jwglxt/menu?ticket=SECRET');
  const nodes = [];
  const createElement = (tag) => {
    const node = { tag, style: {}, children: [], setAttribute() {},
      appendChild(child) { this.children.push(child); child.parentNode = this; },
      removeChild(child) { this.children.splice(this.children.indexOf(child), 1); } };
    nodes.push(node);
    return node;
  };
  const body = createElement('body');
  const document = { body, createElement, querySelector: () => null,
    getElementById: (id) => body.children.find((n) => n.id === id) };
  class DOMParser {
    parseFromString() {
      const option = (value, textContent, selected = false) => ({ value, textContent, selected });
      return { querySelector: (selector) => ({ options: selector.includes('xnm') ?
        [option('2025', '2025-2026'), option('2026', '2026-2027 SECRET', true)] :
        [option('3', '秋'), option('16', '春', true), option('32', '夏'), option('2026123456', 'SECRET')] }) };
    }
  }
  const requests = [];
  const replies = ['<select>', '{"kbList":[],"xsxx":{"xm":"SECRET"}}', '{"kbList":[]}', JSON.stringify({
    studentName: '张三', kbList: [{ xh: '2026123456', token: 'SECRET', xm: { studentName: '张三' },
      kcmc: '数学', xqj: '1', jcs: '1-2', zcd: '1-16周' }], sjkList: [{ kcmc: { ticket: 'SECRET' } }],
  }), '[{"jcmc":"1","qssj":{"password":"SECRET"}}]', 'SECRET'];
  await vm.runInNewContext(src, {
    window: { document, frames: [], location }, document, location, DOMParser,
    fetch: async (url, opts) => {
      assert.equal(opts.credentials, 'include');
      requests.push({ url, params: Object.fromEntries(new URLSearchParams(opts.body)) });
      return { ok: true, status: 200, text: async () => replies.shift() };
    },
  });
  assert.equal(requests.length, 2);
  assert.equal(requests[1].params.xqm, '16');
  assert.equal(nodes.some((n) => n.tag === 'textarea'), false);
  const [year, term] = nodes.filter((n) => n.tag === 'select');
  assert.equal(year.value, '2026');
  assert.equal(term.value, '3');
  assert.deepEqual(term.children.map((n) => n.value), ['3', '16', '32']);
  year.value = '2025';
  await nodes.find((n) => n.textContent === '重新读取').onclick();
  assert.equal(requests[2].params.xnm, '2025');
  assert.equal(body.children.length, 1);
  const [newYear, newTerm] = nodes.filter((n) => n.tag === 'select').slice(-2);
  newYear.value = '2026';
  newTerm.value = '3';
  await nodes.find((n) => n.textContent === '重新读取').onclick();
  assert.equal(requests.length, 6);
  assert.equal(requests.filter((r) => r.url.includes('Index.html')).length, 1);
  assert.equal(requests[3].params.xqm, '3');
  assert.equal(requests[4].params.xqm, '3');
  const raw = nodes.find((n) => n.tag === 'textarea').value;
  assert.doesNotMatch(raw, /SECRET|张三|2026123456|studentName|password|token|ticket|xsxx/);
  assert.deepEqual(parsePayload(schoolById('shu'), readPayload(raw)).data.term, { xnm: '2026', xqm: '3' });
});
