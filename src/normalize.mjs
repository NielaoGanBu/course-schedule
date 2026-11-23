// 把正方返回的 kbList 整理成前端好用的格式，同时丢掉学号、姓名等个人信息。

/**
 * 解析周次文本，例如 "1-8周,10-16周(双)"、"5周"、"1-15周(单)"、"3-4周,6周"。
 * 返回升序去重的周数组。
 */
export function parseWeeks(text) {
  const weeks = new Set();
  if (!text) return [];
  for (const raw of String(text).split(/[,，]/)) {
    const part = raw.trim();
    if (!part) continue;
    const odd = /单/.test(part);
    const even = /双/.test(part);
    const m = part.match(/(\d+)\s*(?:-\s*(\d+))?/);
    if (!m) continue;
    const start = Number(m[1]);
    const end = m[2] ? Number(m[2]) : start;
    for (let w = start; w <= end; w++) {
      if (odd && w % 2 === 0) continue;
      if (even && w % 2 === 1) continue;
      weeks.add(w);
    }
  }
  return [...weeks].sort((a, b) => a - b);
}

/** 解析节次，例如 "1-2"、"3-4节"、"5" */
export function parseSections(text) {
  const m = String(text ?? '').match(/(\d+)\s*(?:-\s*(\d+))?/);
  if (!m) return null;
  const start = Number(m[1]);
  const end = m[2] ? Number(m[2]) : start;
  return { start, end };
}

const str = (v) => (v == null ? '' : String(v).trim());

export function normalizeCourse(item) {
  const sections = parseSections(item.jcs ?? item.jc);
  const day = Number(item.xqj);
  if (!sections || !(day >= 1 && day <= 7)) return null;
  return {
    name: str(item.kcmc),
    code: str(item.kch_id || item.kch),
    teacher: str(item.xm),
    room: str(item.cdmc),
    campus: str(item.xqmc),
    day, // 1 = 周一 … 7 = 周日
    startSection: sections.start,
    endSection: sections.end,
    weeks: parseWeeks(item.zcd),
    weeksText: str(item.zcd),
    credit: str(item.xf),
    assessment: str(item.khfsmc),
    classGroup: str(item.jxbmc),
  };
}

/** 整个课表接口的返回 → { term, courses, extra, periods, calendar } */
export function normalizeSchedule(raw, term = {}, { periods = null, calendar = null } = {}) {
  const courses = (raw?.kbList ?? []).map(normalizeCourse).filter(Boolean);
  courses.sort((a, b) => a.day - b.day || a.startSection - b.startSection || a.name.localeCompare(b.name, 'zh'));
  // sjkList 是没有固定上课时间的课（实践、网课等），只保留说明文字
  const extra = (raw?.sjkList ?? []).map((x) => str(x.sjkcgs || x.qtkcgs || x.kcmc)).filter(Boolean);
  return {
    term: { xnm: str(term.xnm), xqm: str(term.xqm) },
    courses,
    extra,
    periods, // [{ n, start: "08:00", end: "08:40", part: "上午" }]
    calendar, // { start: "2026-09-07", end: "2027-02-19" }，第 1 周从 start 所在的周一算起
    fetchedAt: new Date().toISOString(),
  };
}
