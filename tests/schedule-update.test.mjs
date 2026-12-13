import test from 'node:test';
import assert from 'node:assert/strict';
import { createScheduleUpdates } from '../web/schedule-update.mjs';

const term = { xnm: '2026', xqm: '3' };
function schedule(room = '一教') {
  return { term, courses: [{ name: '物理', day: 1, startSection: 1, endSection: 2, weeks: [1, 2], room }] };
}

function fixture() {
  const state = {
    username: '甲', savedAt: 100, changes: [], week: 2, view: 'week',
    data: { ...schedule(), calendar: { start: '2026-09-07' }, exams: [{ name: '物理' }],
      periods: [{ n: 1, start: '08:00', end: '08:40' }] },
  };
  const store = { saved: [], fail: false };
  const updates = createScheduleUpdates(state, value => {
    if (store.fail) throw new Error('写入失败');
    store.saved.push(structuredClone(value));
  });
  const preview = (body, name = '甲') => updates.preview(updates.begin(), name, body);
  return { state, store, updates, preview };
}

test('预览只读，取消后不落盘；确认只保存课表，撤销恢复原时间、对比和考试', () => {
  const { state, store, updates, preview } = fixture();
  const before = structuredClone(state);
  const body = Object.freeze({ ...schedule('二教'), password: '不应入库' });
  const next = preview(body);
  assert.deepEqual(next.changes.map(x => x.action), ['移除', '新增']);
  assert.deepEqual(state, before);
  assert.equal(store.saved.length, 0);
  updates.cancel();
  assert.equal(updates.confirm(), false);
  assert.equal(store.saved.length, 0);

  preview(body);
  assert.ok(updates.confirm());
  assert.equal(updates.confirm(), false);
  assert.equal(store.saved.length, 1);
  assert.deepEqual(Object.keys(store.saved[0]).sort(), ['changes', 'data', 'savedAt', 'username']);
  assert.doesNotMatch(JSON.stringify(store.saved), /不应入库/);
  assert.equal(state.data.courses[0].room, '二教');
  assert.deepEqual(state.data.calendar, before.data.calendar);
  assert.deepEqual(state.data.periods, before.data.periods);
  assert.deepEqual(state.data.exams, before.data.exams);
  assert.equal(state.data.examsStale, true);
  assert.ok(updates.canUndo());
  assert.ok(updates.undo());
  assert.equal(updates.undo(), false);
  assert.equal(store.saved.length, 2);
  assert.deepEqual(state.data, before.data);
  assert.equal(state.savedAt, before.savedAt);
  assert.deepEqual(state.changes, before.changes);
  assert.deepEqual(store.saved[1].data, before.data);
});

test('排课不变也能预览并确认新的考试结果；空数组不是读取失败', () => {
  const { state, updates, preview } = fixture();
  const next = preview({ ...schedule(), exams: [] });
  assert.deepEqual(next.changes, []);
  assert.equal(state.data.exams.length, 1);
  updates.confirm();
  assert.deepEqual(state.data.exams, []);
  assert.ok(!state.data.examsStale);
  assert.ok(updates.undo());
  assert.equal(state.data.exams.length, 1);
});

test('空课表、格式错误、写入失败不破坏已存课表或撤销机会', () => {
  const { state, store, updates, preview } = fixture();
  preview(schedule('二教'));
  updates.confirm();
  const before = structuredClone(state);
  assert.throws(() => preview({ term, courses: [] }), /空课表/);
  for (const bad of [null, { term, courses: [null] }, { ...schedule(), extra: {} }]) {
    assert.throws(() => preview(bad), /格式异常/);
    assert.equal(updates.confirm(), false);
  }
  preview(schedule('三教'));
  store.fail = true;
  assert.throws(() => updates.confirm(), /写入失败/);
  updates.cancel();
  assert.throws(() => updates.undo(), /写入失败/);
  assert.ok(updates.canUndo());
  assert.equal(store.saved.length, 1);
  assert.deepEqual(state, before);
  store.fail = false;
  assert.ok(updates.undo());
});

test('更新只可撤销一次，重启后不从持久化数据恢复撤销记录', () => {
  const { state, store, updates, preview } = fixture();
  preview(schedule('二教'));
  updates.confirm();
  preview(schedule('三教'));
  updates.confirm();
  const reopened = createScheduleUpdates(store.saved.at(-1), () => assert.fail());
  assert.equal(reopened.canUndo(), false);
  assert.ok(updates.undo());
  assert.equal(state.data.courses[0].room, '二教');
  assert.equal(updates.undo(), false);
});

test('账号或学期变化不沿用对比、考试、校历或撤销记录', () => {
  for (const [name, differentTerm] of [['乙', term], ['甲', { ...term, xqm: '12' }], ['甲', { ...term, xnm: '2027' }]]) {
    const { state, updates, preview } = fixture();
    preview(schedule('二教'));
    updates.confirm();
    const next = preview({ ...schedule(), term: differentTerm }, name);
    assert.equal(next.changes, null);
    assert.equal(next.data.exams, null);
    assert.equal(next.data.calendar, null);
    assert.equal(next.data.periods, null);
    assert.ok(updates.confirm());
    assert.equal(state.username, name);
    assert.equal(updates.undo(), false);
  }
});

test('迟到的响应、取消、退出和已失效的预览均不能覆盖当前课表', () => {
  const { state, store, updates, preview } = fixture();
  const first = updates.begin();
  preview(schedule('二教'));
  assert.ok(first.aborted);
  assert.equal(updates.preview(first, '乙', schedule('三教')), null);
  assert.ok(updates.confirm());
  assert.equal(state.data.courses[0].room, '二教');
  const second = updates.begin();
  updates.cancel();
  assert.equal(updates.preview(second, '甲', schedule()), null);
  preview(schedule('三教'));
  updates.clear();
  assert.equal(updates.confirm(), false);
  assert.equal(updates.undo(), false);
  preview(schedule('四教'));
  state.data = schedule('五教');
  assert.equal(updates.confirm(), false);
  assert.equal(store.saved.length, 1);
});
