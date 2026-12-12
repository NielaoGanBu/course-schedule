// 分享链接的数据格式（和安卓 ShareCodec.kt 一致）：
//   https://kb.nyqking.top/s/#<base64url(deflate-raw(UTF-8 JSON))>
// 数据只放在 # 后面，浏览器不会把它发给服务器。
//
// t = "o"：一段具体的课（某一周或某一天），已经按校历处理好放假和调休
//   { v: 1, t: "o", n: "昵称", title: "第 13 周", items: [[日期, 开始, 结束, 名称, 地点, 类型]] }
//   类型：c 课程，e 考试，a 自己的日程
// t = "c"：整学期课表（给室友对比空闲用）
//   { v: 1, t: "c", n: "昵称", m: "第 1 周周一", p: [[节次, 开始, 结束]], c: [[课名, 教室, 星期, 起始节, 结束节, 周次位图]] }

export async function decodeShare(fragment) {
  const b64 = String(fragment || '').replace(/^#/, '').replace(/-/g, '+').replace(/_/g, '/');
  if (!b64) throw new Error('链接里没有课表数据');
  const padded = b64 + '='.repeat((4 - (b64.length % 4)) % 4);
  const bytes = Uint8Array.from(atob(padded), (ch) => ch.charCodeAt(0));
  const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('deflate-raw'));
  const data = JSON.parse(await new Response(stream).text());
  if (data?.v !== 1 || !['o', 'c'].includes(data.t)) throw new Error('看不懂这个链接，可能需要更新上理课表');
  return data;
}

const pad2 = (n) => String(n).padStart(2, '0');
const iso = (d) => `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;

function parseDate(s) {
  const [y, m, d] = s.split('-').map(Number);
  return new Date(y, m - 1, d);
}

/** 整学期课表 → 第 week 周每一次课，格式同 t="o" 的 items */
export function weekItems(data, week) {
  if (!Number.isInteger(week) || week < 1 || week > 32) return [];
  const monday = parseDate(data.m);
  const periods = new Map(data.p.map(([n, start, end]) => [n, { start, end }]));
  const items = [];
  for (const [name, room, day, s, e, mask] of data.c) {
    if (!((mask >>> (week - 1)) & 1)) continue;
    const date = new Date(monday);
    date.setDate(monday.getDate() + (week - 1) * 7 + day - 1);
    items.push([iso(date), periods.get(s)?.start || '', periods.get(e)?.end || '', name, room, 'c']);
  }
  return items.sort((a, b) => (a[0] + a[1]).localeCompare(b[0] + b[1]));
}

/** 今天落在整学期课表的第几周（学期外返回最近的一周） */
export const lastWeek = data => data.c.reduce((m, c) => Math.max(m, 32 - Math.clz32(c[5] >>> 0)), 1);

export function currentWeek(data, today = new Date()) {
  const monday = parseDate(data.m);
  const max = lastWeek(data);
  const w = Math.floor((today - monday) / (7 * 86400000)) + 1;
  return Math.min(Math.max(w, 1), max);
}
