import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseWeeks, parseSections, normalizeSchedule, normalizeGrades, normalizeFreeRooms, usstGpaFromScore } from '../src/normalize.mjs';
import { defaultTerm, parseCalendar } from '../src/usst.mjs';

test('parseCalendar 读出首页校历的学期起止', () => {
  const html = '<div>日历 &nbsp; 2026-2027学年1学期(2026-09-07至2027-02-19)</div>';
  assert.deepEqual(parseCalendar(html), { xnm: '2026', xqm: '3', start: '2026-09-07', end: '2027-02-19' });
  assert.equal(parseCalendar('2026-2027学年2学期(2027-02-22至2027-07-09)').xqm, '12');
  assert.equal(parseCalendar('<p>没有校历</p>'), null);
});

test('parseWeeks 处理区间、单周、双周和多段', () => {
  assert.deepEqual(parseWeeks('1-4周'), [1, 2, 3, 4]);
  assert.deepEqual(parseWeeks('5周'), [5]);
  assert.deepEqual(parseWeeks('1-7周(单)'), [1, 3, 5, 7]);
  assert.deepEqual(parseWeeks('2-8周(双)'), [2, 4, 6, 8]);
  assert.deepEqual(parseWeeks('1-3周,6周,9-12周(双)'), [1, 2, 3, 6, 10, 12]);
  assert.deepEqual(parseWeeks('3-4周，3周'), [3, 4]);
  assert.deepEqual(parseWeeks(''), []);
  assert.deepEqual(parseWeeks(undefined), []);
});

test('parseSections', () => {
  assert.deepEqual(parseSections('1-2'), { start: 1, end: 2 });
  assert.deepEqual(parseSections('3-5节'), { start: 3, end: 5 });
  assert.deepEqual(parseSections('9'), { start: 9, end: 9 });
  assert.equal(parseSections(''), null);
});

test('normalizeSchedule 排序、丢弃个人信息和无效条目', () => {
  const raw = {
    xsxx: { XM: '张三', XH: '2335000000' },
    kbList: [
      { kcmc: '大学物理', xm: '李老师', cdmc: '教学楼A101', xqj: '3', jcs: '3-4', zcd: '1-16周', xqmc: '军工路校区', xf: '4.0' },
      { kcmc: '高等数学', xm: '王老师', cdmc: '教学楼B202', xqj: '1', jcs: '1-2', zcd: '1-15周(单)', khfsmc: '考试' },
      { kcmc: '坏数据', xqj: '0', jcs: '1-2' },
    ],
    sjkList: [{ sjkcgs: '军事理论 王老师 1-8周 网课' }],
  };
  const s = normalizeSchedule(raw, { xnm: '2026', xqm: '3' });
  assert.equal(s.courses.length, 2);
  assert.equal(s.courses[0].name, '高等数学');
  assert.deepEqual(s.courses[0].weeks, [1, 3, 5, 7, 9, 11, 13, 15]);
  assert.equal(s.courses[1].day, 3);
  assert.equal(s.courses[1].campus, '军工路校区');
  assert.deepEqual(s.extra, ['军事理论 王老师 1-8周 网课']);
  assert.deepEqual(s.term, { xnm: '2026', xqm: '3' });
  const text = JSON.stringify(s);
  assert.ok(!text.includes('张三') && !text.includes('2335000000'), '不应带出学生姓名学号');
});

test('defaultTerm 按月份推算学期', () => {
  assert.deepEqual(defaultTerm(new Date(2026, 10, 23)), { xnm: '2026', xqm: '3' });
  assert.deepEqual(defaultTerm(new Date(2027, 0, 10)), { xnm: '2026', xqm: '3' });
  assert.deepEqual(defaultTerm(new Date(2027, 2, 1)), { xnm: '2026', xqm: '12' });
  assert.deepEqual(defaultTerm(new Date(2027, 7, 30)), { xnm: '2027', xqm: '3' });
});

test('usstGpaFromScore 与 normalizeGrades 正确计算绩点且不泄露个人信息', () => {
  // 上理 4.5 满绩：与教务实测 jd 一致
  assert.equal(usstGpaFromScore('96'), 4.5);
  assert.equal(usstGpaFromScore('95'), 4.5);
  assert.equal(usstGpaFromScore('92'), 4.0);
  assert.equal(usstGpaFromScore('86'), 3.5);
  assert.equal(usstGpaFromScore('82'), 3.0);
  assert.equal(usstGpaFromScore('76'), 2.5);
  assert.equal(usstGpaFromScore('73'), 2.0);
  assert.equal(usstGpaFromScore('65'), 1.5);
  assert.equal(usstGpaFromScore('60'), 1.0);
  assert.equal(usstGpaFromScore('55'), 0.0);
  assert.equal(usstGpaFromScore('不及格'), 0);
  assert.equal(usstGpaFromScore('良好'), null);
  assert.equal(usstGpaFromScore('通过'), null);
  const res = normalizeGrades([
    { xnm: '2026', xqm: '3', xqmmc: '1', kch: 'A1', kcmc: '大学物理', xf: '4.0', cj: '90', jd: '4.0', xh: '2400123456', xm: '李四' },
    { xnm: '2026', xqm: '3', xqmmc: '1', kch: 'A2', kcmc: '英语', xf: '2.0', cj: '80', jd: '', xh: '2400123456', xm: '李四' },
  ]);
  assert.equal(res.summary.totalCredits, 6);
  assert.equal(res.summary.passedCredits, 6);
  assert.equal(res.summary.weightedGpa, Number(((4 * 4.0 + 2 * 3.0) / 6).toFixed(3)));
  const json = JSON.stringify(res);
  assert.ok(!json.includes('2400123456') && !json.includes('李四'), '成绩返回不应包含学号姓名');
});

test('normalizeFreeRooms 去重并按教学楼排序', () => {
  const out = normalizeFreeRooms([
    { cdmc: '三教306', lhmc: '三教', xqmc: '军工路校区', zws: '100', cdlbmc: '多媒体' },
    { cdmc: '三教306', lhmc: '三教', xqmc: '军工路校区', zws: '100', cdlbmc: '多媒体' },
    { cdmc: '一教102', lhmc: '一教', xqmc: '军工路校区', zws: '80', cdlbmc: '普通' },
  ]);
  assert.equal(out.rooms.length, 2);
  assert.equal(out.rooms[0].name, '一教102');
  assert.equal(out.rooms[1].seats, 100);
});

test('空成绩不增加已获学分', () => {
  const result = normalizeGrades([{ kcmc: '实验', xf: '3', cj: '' }]);
  assert.equal(result.summary.passedCredits, 0);
});

test('缺少数据字段时拒绝覆盖旧记录，保留合法空列表', async () => {
  const { fetchGrades, fetchExams, fetchFreeRooms, fetchRawSchedule } = await import('../src/usst.mjs');
  const session = { request: async () => ({ text: '{}', url: '', res: {}, chain: [] }), describeCookies: () => [] };
  for (const fetchData of [fetchGrades, fetchExams, fetchFreeRooms, fetchRawSchedule]) {
    await assert.rejects(fetchData(session, { week: 1, day: 1, sections: [1] }), { code: 'BAD_RESPONSE' });
  }
  session.request = async () => ({ text: '{"items":[]}' });
  assert.deepEqual(await fetchExams(session, {}), []);
});
