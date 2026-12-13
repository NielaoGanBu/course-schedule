import { usstGpaFromScore } from './gpa.mjs';

export function gradeStats(items, forecasts = []) {
  let points = 0, credits = 0, earned = 0;
  function include(credit, gpa) {
    if (credit > 0 && Number.isFinite(gpa)) {
      credits += credit;
      points += credit * gpa;
    }
  }
  for (const g of items) {
    if (g.passed) earned += g.credit;
    if (g.scoreText?.trim()) include(g.credit, g.gpa);
  }
  for (const { credit, score } of forecasts) {
    if (Number.isFinite(score) && score >= 0 && score <= 100) include(credit, usstGpaFromScore(score));
  }
  return { earned: +earned.toFixed(2), gpa: credits ? (points / credits).toFixed(3) : '—' };
}

export function examStatus(ex, date, time) {
  if (!ex.date) return 'pending';
  if (ex.date < date || (ex.date === date && ex.end && time >= ex.end)) return 'past';
  if (ex.date === date && ex.start && time >= ex.start && ex.end) return 'live';
  return ex.start && ex.end ? 'upcoming' : 'pending';
}

// 按周次展开后做多重集差，避免同一时段的不同教学班互相覆盖。
export function scheduleChanges(before, after) {
  const changes = new Map();
  function add(data, delta) {
    function count(label, week) {
      if (!changes.has(label)) changes.set(label, new Map());
      const weeks = changes.get(label);
      weeks.set(week, (weeks.get(week) || 0) + delta);
    }
    for (const c of data.courses) {
      const time = '周' + ' 一二三四五六日'[c.day] + ' ' + c.startSection + '–' + c.endSection + ' 节';
      const label = [c.name, time, c.campus, c.room, c.teacher, c.classGroup].filter(Boolean).join(' · ');
      for (const w of new Set(c.weeks.length ? c.weeks : [0])) count(label, w);
    }
    for (const name of data.extra || []) count(name, 0);
  }
  add(before, -1);
  add(after, 1);
  const rows = [];
  for (const [label, counts] of changes) {
    for (const sign of [-1, 1]) {
      const weeks = [...counts.keys()].filter(w => counts.get(w) * sign > 0).sort((a,b) => a-b);
      if (weeks.length) rows.push({ action: sign > 0 ? '新增' : '移除', label, weeks });
    }
  }
  return rows;
}
