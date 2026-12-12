import { test } from 'node:test';
import assert from 'node:assert/strict';
import { deflateRawSync } from 'node:zlib';
import { decodeShare, weekItems, currentWeek } from '../web/s/codec.mjs';
import { normalizeExam } from '../src/normalize.mjs';

const encode = (obj) => '#' + deflateRawSync(Buffer.from(JSON.stringify(obj), 'utf8')).toString('base64url');

test('分享链接：解出某一天的课', async () => {
  const data = { v: 1, t: 'o', n: '小王', title: '12月1日 周二', items: [['2026-12-01', '08:00', '09:25', '高等数学', '三教101', 'c']] };
  assert.deepEqual(await decodeShare(encode(data)), data);
});

test('分享链接：整学期课表按周展开', async () => {
  const data = {
    v: 1, t: 'c', n: '', m: '2026-09-07',
    p: [[1, '08:00', '08:40'], [2, '08:45', '09:25'], [3, '09:45', '10:25']],
    c: [['高数', '三教101', 3, 1, 2, 0b10], ['物理', '一教2', 1, 3, 3, 0b11]],
  };
  const decoded = await decodeShare(encode(data));
  assert.deepEqual(weekItems(decoded, 2), [
    ['2026-09-14', '09:45', '10:25', '物理', '一教2', 'c'],
    ['2026-09-16', '08:00', '09:25', '高数', '三教101', 'c'],
  ]);
  assert.equal(weekItems(decoded, 1).length, 1);
  assert.equal(currentWeek(decoded, new Date(2026, 8, 15)), 2);
  assert.equal(currentWeek(decoded, new Date(2027, 0, 1)), 2, '学期外取最近的一周');
});

test('分享链接：坏数据给出可读的错误', async () => {
  await assert.rejects(decodeShare(''), /没有课表数据/);
  await assert.rejects(decodeShare(encode({ v: 9, t: 'o' })), /看不懂/);
});

test('normalizeExam：已公布和未公布的考试', () => {
  assert.deepEqual(
    normalizeExam({ kcmc: '高等数学A(2)', ksmc: '期末考试', kssj: '2027-01-08(9:00-11:00)', cdmc: '三教101', zwh: '23', cdxqmc: '军工路校区', xm: '张三', xh: '2335' }),
    { name: '高等数学A(2)', exam: '期末考试', date: '2027-01-08', start: '09:00', end: '11:00', room: '三教101', seat: '23', campus: '军工路校区', published: true },
  );
  const hidden = normalizeExam({ kcmc: '线性代数B', ksmc: '期末考试', kssj: '未放开不可查', cdmc: '未放开不可查', zwh: '未放开不可查', xqmc: '军工路校区' });
  assert.equal(hidden.published, false);
  assert.equal(hidden.date, null);
  assert.equal(hidden.room, '');
  assert.equal(hidden.campus, '军工路校区');
  assert.equal(normalizeExam({}), null);
});

test('整学期分享不会在第 33 周重复第一周', () => {
  const data = { m: '2026-09-07', p: [], c: [['物理', '', 1, 1, 2, 1]] };
  assert.deepEqual(weekItems(data, 33), []);
});
