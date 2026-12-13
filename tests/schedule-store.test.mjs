import test from 'node:test';
import assert from 'node:assert/strict';
import { createScheduleStore, STORE_KEY } from '../web/schedule-store.mjs';
import { createScheduleUpdates } from '../web/schedule-update.mjs';

const empty = { all: {}, one: {} };
const marks = { all: { 物理: '只属于甲' }, one: { '物理|1|1|1': '单节' } };
const oldKey = 'usst-kb:must:v1';

function snapshot(username = '甲', xnm = '2026', xqm = '3') {
  const courses = [{ name: '物理', day: 1, startSection: 1, endSection: 2, weeks: [1] }];
  return { username, savedAt: 10, changes: [], data: { term: { xnm, xqm }, courses } };
}

function fixture() {
  const items = new Map([[oldKey, JSON.stringify(marks)]]);
  let writes = 0;
  const storage = {
    getItem(key) { return items.get(key) ?? null; },
    setItem(key, value) {
      if (storage.fail || key !== STORE_KEY) throw new Error('quota');
      writes++;
      items.set(key, value);
    },
    removeItem(key) {
      if (storage.fail) throw new Error('remove');
      items.delete(key);
    },
  };
  function open() {
    const store = createScheduleStore(() => storage);
    const state = store.load() || {};
    return { store, state, updates: createScheduleUpdates(state, store.save) };
  }
  return { items, storage, open, writes: () => writes };
}

test('旧课表和上次对比仍可读取；未绑定标记保留在原处，不按同名课程自动认领', () => {
  const f = fixture();
  f.items.set(STORE_KEY, JSON.stringify(snapshot()));
  const { store, state } = f.open();
  assert.deepEqual(state, snapshot());
  assert.deepEqual(store.marks, empty);
  assert.equal(f.writes(), 0);
  store.editMarks(state.data, m => { m.all.物理 = '新备注'; });
  assert.deepEqual(f.open().store.marks, { all: { 物理: '新备注' }, one: {} });
  assert.equal(f.items.get(oldKey), JSON.stringify(marks));
  store.logout();
  assert.equal(f.items.has(STORE_KEY), false);
  const other = f.open().store;
  other.save(snapshot('乙'));
  assert.deepEqual(other.marks, empty);
});

test('切换账号、学年或学期只写一次，同名课不继承整门或单节标记', () => {
  for (const target of [snapshot('乙'), snapshot('甲', '2027'), snapshot('甲', '2026', '12')]) {
    const f = fixture();
    const original = snapshot();
    const { store } = f.open();
    store.save(original);
    store.editMarks(original.data, m => Object.assign(m, marks));
    const before = f.writes();
    store.save(target);
    assert.equal(f.writes(), before + 1);
    assert.deepEqual(f.open().state, target);
    assert.deepEqual(f.open().store.marks, empty);
    assert.doesNotMatch(f.items.get(STORE_KEY), /只属于甲|单节/);
    assert.throws(() => store.editMarks(original.data, () => {}), /刷新/);
  }
});

test('同账号刷新和撤销保留最新标记，不把标记编辑回滚到预览时', () => {
  const f = fixture();
  f.open().store.save(snapshot());
  const { state, store, updates } = f.open();
  store.editMarks(state.data, m => Object.assign(m, marks));
  const next = snapshot();
  next.data.courses[0].room = '二教';
  const candidate = updates.preview(updates.begin(), '甲', next.data);
  assert.ok(updates.confirm(candidate));
  assert.deepEqual(f.open().store.marks, marks);
  store.editMarks(state.data, m => { delete m.all.物理; });
  assert.ok(updates.undo(state.data));
  assert.deepEqual(f.open().store.marks, { all: {}, one: marks.one });
  assert.deepEqual(f.open().state, snapshot());
});

test('配额不足或删除失败，不提前修改内存、旧课表、标记或撤销机会', () => {
  const f = fixture();
  f.open().store.save(snapshot());
  const { state, store, updates } = f.open();
  store.editMarks(state.data, m => Object.assign(m, marks));
  const before = f.items.get(STORE_KEY);
  f.storage.fail = true;
  assert.throws(() => store.editMarks(state.data, m => { delete m.all.物理; }), /无法保存/);
  assert.throws(() => store.logout(), /无法保存/);
  const other = updates.preview(updates.begin(), '乙', snapshot('乙').data);
  assert.throws(() => updates.confirm(other), /无法保存/);
  assert.equal(f.items.get(STORE_KEY), before);
  assert.deepEqual(store.marks, marks);
  assert.equal(state.username, '甲');
  f.storage.fail = false;
  const candidate = updates.preview(updates.begin(), '甲', snapshot().data);
  assert.ok(updates.confirm(candidate));
  f.storage.fail = true;
  assert.throws(() => updates.undo(state.data), /无法保存/);
  f.storage.fail = false;
  assert.ok(updates.undo(state.data));
  assert.deepEqual(f.open().store.marks, marks);
});

test('未收到 storage 事件时，旧标签页也不能保存、撤销、改标记或登出另一个会话', () => {
  for (const change of ['切换账号', '切换学期', '退出', '退出后以相同数据重登']) {
    const f = fixture();
    f.open().store.save(snapshot());
    const { store, state, updates } = f.open();
    const candidate = updates.preview(updates.begin(), '甲', snapshot().data);
    updates.confirm(candidate);
    const other = f.open();
    if (change === '切换账号') other.store.save(snapshot('乙'));
    else if (change === '切换学期') other.store.save(snapshot('甲', '2026', '12'));
    else {
      other.store.logout();
      if (change === '退出后以相同数据重登') other.store.save(other.state);
    }
    const latest = f.items.get(STORE_KEY);
    assert.throws(() => store.editMarks(state.data, m => Object.assign(m, marks)), /刷新/);
    assert.throws(() => store.save(snapshot()), /刷新/);
    assert.throws(() => updates.undo(state.data), /刷新/);
    assert.throws(() => store.logout(), /刷新/);
    assert.equal(f.items.get(STORE_KEY), latest);
  }
});

test('锁排队后取消 A 并打开 B，迟到的确认不能保存 B 或清除原账号标记', async () => {
  const f = fixture();
  f.open().store.save(snapshot());
  const { store, state, updates } = f.open();
  store.editMarks(state.data, m => Object.assign(m, marks));
  const before = f.items.get(STORE_KEY);
  const count = f.writes();
  const a = updates.preview(updates.begin(), '甲', snapshot().data);
  let release;
  const lock = new Promise(resolve => { release = resolve; });
  const queued = lock.then(() => updates.confirm(a));
  updates.cancel();
  const b = updates.preview(updates.begin(), '乙', snapshot('乙').data);
  release();
  assert.equal(await queued, false);
  assert.equal(f.writes(), count);
  assert.equal(f.items.get(STORE_KEY), before);
  assert.equal(state.username, '甲');
  assert.deepEqual(store.marks, marks);
  assert.equal(updates.canUndo(), false);
  assert.ok(updates.confirm(b));
  assert.equal(state.username, '乙');
  assert.deepEqual(store.marks, empty);
});
