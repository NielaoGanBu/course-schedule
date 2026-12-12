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

const HIDDEN = /未放开|不可查/;
const shown = (v) => (HIDDEN.test(str(v)) ? '' : str(v));

/**
 * 一条考试安排 → { name, exam, date, start, end, room, seat, campus, published }。
 * 教务的考试时间形如 "2027-01-08(14:00-16:00)"；还没公布时是“未放开不可查”，此时 date/start/end 为 null。
 * 只保留考试本身的信息，学号、姓名、班级等一律丢掉。
 */
export function normalizeExam(item) {
  const name = str(item?.kcmc);
  if (!name) return null;
  const m = str(item.kssj).match(/(\d{4}-\d{2}-\d{2})\s*\(?\s*(\d{1,2}:\d{2})\s*[-~至]\s*(\d{1,2}:\d{2})/);
  const pad = (t) => t.padStart(5, '0');
  return {
    name,
    exam: str(item.ksmc),
    date: m ? m[1] : null,
    start: m ? pad(m[2]) : null,
    end: m ? pad(m[3]) : null,
    room: shown(item.cdmc),
    seat: shown(item.zwh),
    campus: shown(item.cdxqmc) || shown(item.xqmc),
    published: Boolean(m),
  };
}

/** 整个课表接口的返回 → { term, courses, extra, periods, calendar, exams } */
export function normalizeSchedule(raw, term = {}, { periods = null, calendar = null, exams = null } = {}) {
  const courses = (raw?.kbList ?? []).map(normalizeCourse).filter(Boolean);
  courses.sort((a, b) => a.day - b.day || a.startSection - b.startSection || a.name.localeCompare(b.name, 'zh'));
  if (raw.kbList?.length && !courses.length) throw new Error('没有可识别的课程记录');
  // sjkList 是没有固定上课时间的课（实践、网课等），只保留说明文字
  const extra = (raw?.sjkList ?? []).map((x) => str(x.sjkcgs || x.qtkcgs || x.kcmc)).filter(Boolean);
  return {
    term: { xnm: str(term.xnm), xqm: str(term.xqm) },
    courses,
    extra,
    periods, // [{ n, start: "08:00", end: "08:40", part: "上午" }]
    calendar, // { start: "2026-09-07", end: "2027-02-19" }，第 1 周从 start 所在的周一算起
    exams: exams == null ? null : exams.map(normalizeExam).filter(Boolean)
      .sort((a, b) => (a.date || '9999').localeCompare(b.date || '9999') || (a.start || '').localeCompare(b.start || '')),
    fetchedAt: new Date().toISOString(),
  };
}

/**
 * 上海理工大学绩点换算兜底，满绩 4.5（《全日制本科生学籍管理细则》上理工〔2016〕156 号第十七条）：
 * 95–100 → 4.5，90–94 → 4.0，85–89 → 3.5，80–84 → 3.0，75–79 → 2.5，70–74 → 2.0，61–69 → 1.5，60 → 1.0，≤59 → 0。
 * 教务返回 jd 时一律用教务的 jd（实测与上表一致）；这里只在 jd 为空时兜底。
 * 等级制（优秀、良好等）细则里没有一一对应的绩点，不猜：只有不及格类记 0，其余不计入绩点。
 */
export function usstGpaFromScore(scoreText) {
  const t = str(scoreText);
  if (!t) return null;
  if (/^(不及格|不合格|缺考)$/.test(t)) return 0;
  const n = Number(t);
  if (!Number.isFinite(n)) return null;
  if (n >= 95) return 4.5;
  if (n >= 90) return 4.0;
  if (n >= 85) return 3.5;
  if (n >= 80) return 3.0;
  if (n >= 75) return 2.5;
  if (n >= 70) return 2.0;
  if (n > 60) return 1.5;
  if (n >= 60) return 1.0;
  return 0.0;
}

const XQM_LABEL = { 3: '1', 12: '2', 16: '3' };

/** 一条成绩记录 → 清洗后的精简对象（丢弃学号、姓名、学院、班级等所有个人信息） */
export function normalizeGrade(item) {
  const name = str(item?.kcmc);
  if (!name) return null;
  const xnm = str(item.xnm);
  const xqm = str(item.xqm);
  const xqNum = str(item.xqmmc) || XQM_LABEL[xqm] || xqm;
  const scoreText = str(item.cj);
  const scoreNum = Number.isFinite(Number(scoreText)) && scoreText !== '' ? Number(scoreText) : null;
  const creditNum = Number.isFinite(Number(item.xf)) ? Number(item.xf) : 0;
  const rawJd = str(item.jd);
  const gpa = rawJd !== '' && Number.isFinite(Number(rawJd)) ? Number(rawJd) : usstGpaFromScore(scoreText);
  const passed = scoreNum != null ? scoreNum >= 60 : /^(优秀|良好|中等|及格|合格|通过|优|良|中)$/.test(scoreText);
  return {
    courseId: str(item.kch_id || item.kch || name),
    name,
    xnm,
    xqm,
    termKey: xnm && xqNum ? `${xnm}-${xqNum}` : 'other',
    termLabel: xnm ? `${xnm}-${Number(xnm) + 1} 第${xqNum || '?'}学期` : '其他学期',
    credit: creditNum,
    scoreText,
    scoreNum,
    gpa,
    nature: str(item.kcxzmc || item.kclbmc),
    examType: str(item.ksxz),
    passed,
  };
}

export function normalizeGrades(items = []) {
  const list = items.map(normalizeGrade).filter(Boolean);
  list.sort((a, b) => b.termKey.localeCompare(a.termKey) || b.credit - a.credit || a.name.localeCompare(b.name, 'zh'));
  let totalCredits = 0;
  let passedCredits = 0;
  let gpaCredits = 0;
  let gpaPoints = 0;
  for (const g of list) {
    totalCredits += g.credit;
    if (g.passed) passedCredits += g.credit;
    if (g.gpa != null && g.credit > 0) {
      gpaCredits += g.credit;
      gpaPoints += g.gpa * g.credit;
    }
  }
  const weightedGpa = gpaCredits > 0 ? Number((gpaPoints / gpaCredits).toFixed(3)) : 0;
  return {
    items: list,
    summary: {
      totalCredits: Number(totalCredits.toFixed(2)),
      passedCredits: Number(passedCredits.toFixed(2)),
      weightedGpa,
      count: list.length,
    },
    fetchedAt: new Date().toISOString(),
  };
}

/** 一条空教室记录 → { name, building, campus, seats, type } */
export function normalizeFreeRoom(item) {
  const name = str(item?.cdmc);
  if (!name) return null;
  const building = str(item.lhmc || item.lh) || (name.match(/^([^\dA-Za-z]+(?:[A-Za-z]区)?)/)?.[1] || '其他');
  return {
    name,
    building,
    campus: str(item.xqmc),
    seats: Number.isFinite(Number(item.zws)) ? Number(item.zws) : 0,
    type: str(item.cdlbmc),
  };
}

const BUILDING_ORDER = ['一教', '二教', '三教', '四教', '五教', '综合楼', '公共实验楼'];
const buildingRank = (b) => {
  const idx = BUILDING_ORDER.findIndex((p) => b.startsWith(p));
  return idx === -1 ? 99 : idx;
};

export function normalizeFreeRooms(items = []) {
  const seen = new Set();
  const rooms = [];
  for (const raw of items) {
    const r = normalizeFreeRoom(raw);
    if (!r || seen.has(r.name)) continue;
    seen.add(r.name);
    rooms.push(r);
  }
  rooms.sort(
    (a, b) =>
      buildingRank(a.building) - buildingRank(b.building) ||
      a.building.localeCompare(b.building, 'zh') ||
      a.name.localeCompare(b.name, 'zh', { numeric: true }),
  );
  return { rooms, fetchedAt: new Date().toISOString() };
}
