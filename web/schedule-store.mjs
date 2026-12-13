// 课表与标记必须一起提交。沿用课表键，让旧缓存可读；独立的旧标记没有账号、学期，
// 不能凭同名课程猜所属人。既不读入，也不改写那份旧数据。
export const STORE_KEY = 'usst-kb:v1';
const emptyMarks = () => ({ all: {}, one: {} });
const stale = () => new Error('本机课表或标记已在其他页面更改，请刷新页面后再试。');
const storageError = () => new Error('无法保存课表或标记，请检查浏览器存储权限和空间后重试。');

function hasScope(record) {
  const term = record?.data?.term;
  return [record?.username, term?.xnm, term?.xqm].every(v => typeof v === 'string' && v.trim());
}

export function sameScope(a, b) {
  return hasScope(a) && a.username === b?.username && a.data.term.xnm === b.data?.term?.xnm
    && a.data.term.xqm === b.data?.term?.xqm;
}

// 回调是同步的；支持 Web Locks 的浏览器把跨页的「核对、写入」也串行化。
export function writeSchedule(action) {
  return navigator.locks?.request ? navigator.locks.request(STORE_KEY, async () => action()) : action();
}

export function createScheduleStore(storage = () => localStorage) {
  let raw = null, record = null, memoryOnly = false;
  function load() {
    try { raw = storage().getItem(STORE_KEY); }
    catch { memoryOnly = true; return null; } // 隐私模式：本页不再尝试覆盖不可读的缓存
    let value;
    try { value = JSON.parse(raw); } catch { return null; }
    if (!Array.isArray(value?.data?.courses)) return null;
    const { data, username = '', savedAt, changes, revision, must } = value;
    const snapshot = { data, username, savedAt, changes };
    const bound = typeof revision === 'string' && revision && hasScope(snapshot);
    record = { ...snapshot, must: bound && must?.all && must?.one ? must : emptyMarks() };
    return snapshot;
  }

  function isCurrent() {
    if (memoryOnly) return true;
    // 不等 storage 事件；包括跨页撤销后看似相同、但提交代号已变的课表。
    try { return storage().getItem(STORE_KEY) === raw; }
    catch { return false; }
  }

  function commit(snapshot, must) {
    const { data, username, savedAt, changes } = snapshot;
    const revision = crypto.getRandomValues(new Uint32Array(4)).join('-');
    const next = { data, username, savedAt, changes, revision, must };
    const text = JSON.stringify(next);
    if (!isCurrent()) throw stale();
    try { if (!memoryOnly) storage().setItem(STORE_KEY, text); }
    catch { throw storageError(); }
    // setItem 成功才替换内存；失败时连标记编辑也不能先改掉旧对象。
    raw = text;
    record = next;
  }

  return {
    load, isCurrent,
    get marks() { return record?.must || emptyMarks(); },
    save(snapshot) {
      commit(snapshot, sameScope(record, snapshot) ? record.must : emptyMarks());
    },
    editMarks(owner, edit) {
      if (!record || owner !== record.data) throw stale();
      if (!hasScope(record)) throw new Error('请先登录并读取当前学期课表，再设置课程标记。');
      const next = { all: { ...record.must.all }, one: { ...record.must.one } };
      edit(next);
      commit(record, next);
    },
    logout() {
      if (!isCurrent()) throw stale();
      try { if (!memoryOnly) storage().removeItem(STORE_KEY); }
      catch { throw storageError(); }
      raw = record = null;
    },
  };
}
