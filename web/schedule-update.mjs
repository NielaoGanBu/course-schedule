import { scheduleChanges } from './study.mjs';

const validCourse = c => typeof c?.name === 'string' && c.name.trim()
  && Number.isInteger(c.day) && c.day >= 1 && c.day <= 7
  && Number.isInteger(c.startSection) && c.startSection > 0
  && Number.isInteger(c.endSection) && c.endSection >= c.startSection
  && Array.isArray(c.weeks) && c.weeks.every(w => Number.isInteger(w) && w > 0)
  && (c.teacher == null || typeof c.teacher === 'string');

// 只接收课表接口的字段，不在响应或旧课表上原地补齐数据。
function prepare(before, username, body) {
  const { term, courses, extra = [], periods, calendar, exams, fetchedAt } = body || {};
  const { xnm, xqm } = term || {};
  if (typeof xnm !== 'string' || !xnm || typeof xqm !== 'string' || !xqm
      || !Array.isArray(courses) || !courses.every(validCourse)
      || !Array.isArray(extra) || !extra.every(name => typeof name === 'string')) {
    throw new Error('课表格式异常，已保留原数据。');
  }
  const old = before.data;
  const sameTerm = username === before.username && old?.term?.xnm === xnm && old.term.xqm === xqm;
  const data = {
    term: { xnm, xqm }, courses, extra, fetchedAt,
    periods: Array.isArray(periods) && periods.length && periods.every(p =>
      Number.isInteger(p?.n) && typeof p.start === 'string' && typeof p.end === 'string') ? periods : null,
    calendar: typeof calendar?.start === 'string' ? calendar : null,
    exams: Array.isArray(exams) && exams.every(ex => typeof ex?.name === 'string' &&
      [ex.date, ex.start, ex.end].every(v => v == null || typeof v === 'string')) ? exams : null,
  };
  if (sameTerm) {
    if (old.courses.length && !courses.length) throw new Error('本次返回空课表，已保留原数据。');
    data.calendar ??= old.calendar;
    data.periods ??= old.periods;
    if (data.exams == null && Array.isArray(old.exams)) {
      data.exams = old.exams;
      data.examsStale = true;
    }
  }
  return { data, username, changes: sameTerm ? scheduleChanges(old, data) : null };
}

// 请求、预览和一次撤销都只属于当前页面。保留课表快照，不保留整个 UI 状态或登录表单。
export function createScheduleUpdates(state, save) {
  let request, pending, undo;
  function snapshot() {
    const { data, username, savedAt, changes } = state;
    return { data, username, savedAt, changes };
  }
  const current = base => base && base.data === state.data && base.username === state.username;
  function cancel() {
    request?.controller.abort();
    request = pending = null;
  }
  function apply(next, view) {
    save(next); // 若写入失败，当前课表与撤销机会都不动。
    Object.assign(state, next, { week: null, view });
  }
  return {
    begin() {
      cancel();
      request = { controller: new AbortController(), before: snapshot() };
      return request.controller.signal;
    },
    preview(signal, username, body) {
      if (!request || signal !== request.controller.signal || !current(request.before)) return null;
      pending = Object.freeze(prepare(request.before, username, body));
      return pending;
    },
    // 等待跨页写锁时用户可能已取消并重新预览。只提交点击时展示的那一份。
    confirm(candidate) {
      if (!pending || pending !== candidate || !current(request.before)) return false;
      const next = { ...pending, savedAt: Date.now() };
      apply(next, next.changes ? 'me' : 'today');
      undo = next.changes ? { after: next, before: request.before } : null;
      cancel();
      return true;
    },
    canUndo() {
      return !!undo && current(undo.after);
    },
    undo(owner) {
      if (request || !undo || owner !== undo.after.data || !current(undo.after)) return false;
      apply(undo.before, 'me');
      undo = null;
      cancel();
      return true;
    },
    cancel,
    clear() { cancel(); undo = null; },
  };
}
