// 本地自测：用 .env 里的账号登录并拉课表。
//   npm run fetch              当前学期
//   npm run fetch -- 2026 12   指定学年和学期（3 第一学期，12 第二学期，16 第三学期）
// 原始返回存到 data/raw/（已被 .gitignore 排除，含个人信息），整理后的课表存到 data/schedule.json。

import { mkdir, writeFile } from 'node:fs/promises';
import { login, fetchScheduleBundle, defaultTerm } from '../src/usst.mjs';
import { normalizeSchedule } from '../src/normalize.mjs';

const [xnmArg, xqmArg] = process.argv.slice(2);
const term = xnmArg ? { xnm: xnmArg, xqm: xqmArg || '3' } : defaultTerm();
const { USST_USERNAME, USST_PASSWORD } = process.env;
if (!USST_USERNAME || !USST_PASSWORD) {
  console.error('请先把 .env.example 复制为 .env，填上 USST_USERNAME 和 USST_PASSWORD');
  process.exit(1);
}

const DAYS = ['', '周一', '周二', '周三', '周四', '周五', '周六', '周日'];

try {
  console.log(`登录统一身份认证…（学期 ${term.xnm}-${term.xqm}）`);
  const session = await login(USST_USERNAME, USST_PASSWORD);
  console.log('已进入教务系统，拉取课表…');
  const { raw, periods, calendar, exams } = await fetchScheduleBundle(session, term);
  await mkdir('data/raw', { recursive: true });
  await writeFile(`data/raw/kb-${term.xnm}-${term.xqm}.json`, JSON.stringify(raw, null, 2));
  const schedule = normalizeSchedule(raw, term, { periods, calendar, exams });
  await writeFile('data/schedule.json', JSON.stringify(schedule, null, 2));
  console.table(
    schedule.courses.map((c) => ({
      星期: DAYS[c.day],
      节次: `${c.startSection}-${c.endSection}`,
      课程: c.name,
      教师: c.teacher,
      教室: c.room,
      周次: c.weeksText,
    })),
  );
  if (schedule.extra.length) console.log('无固定时间的课：\n- ' + schedule.extra.join('\n- '));
  console.log(`节次时间：${periods ? periods.map((p) => `${p.n} ${p.start}-${p.end}`).join('，') : '没拿到'}`);
  console.log(`本学期：${calendar ? `${calendar.start} 至 ${calendar.end}` : '没拿到'}`);
  console.log(`共 ${schedule.courses.length} 条，已写入 data/schedule.json；原始数据在 data/raw/`);
} catch (err) {
  console.error(`失败 [${err.code || 'ERROR'}]：${err.message}`);
  if (err.detail) {
    await mkdir('data/raw', { recursive: true });
    await writeFile('data/raw/debug-response.html', err.detail.body);
    console.error(`HTTP ${err.detail.status}，最终地址 ${err.detail.url}`);
    console.error(`跳转链：${err.detail.chain.join(' → ')}`);
    if (err.detail.loginChain) console.error(`登录跳转链：\n  ${err.detail.loginChain.join('\n  ')}`);
    if (err.detail.cookies) console.error(`持有的 cookie：${err.detail.cookies.join(', ')}`);
    if (err.detail.landing != null) await writeFile('data/raw/debug-landing.html', err.detail.landing);
    console.error('返回内容已存到 data/raw/debug-response.html');
  }
  process.exit(1);
}
