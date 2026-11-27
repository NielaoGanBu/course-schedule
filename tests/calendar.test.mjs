import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

const web = new URL('../web/calendar.json', import.meta.url);
const bundled = new URL('../android/app/src/main/assets/calendar.json', import.meta.url);

// 服务器上只部署 package.json/src/web/tests，没有 android/ 目录，这条只在本机仓库里检查
test('安卓内置的校历和网站上的 calendar.json 一致', async (t) => {
  const copy = await readFile(bundled, 'utf8').catch(() => null);
  if (copy === null) return t.skip('没有 android/ 目录');
  assert.equal(copy, await readFile(web, 'utf8'));
});

test('校历每一天要么停课，要么指明按哪天上课', async () => {
  const { days } = JSON.parse(await readFile(web, 'utf8'));
  for (const [date, day] of Object.entries(days)) {
    assert.match(date, /^\d{4}-\d{2}-\d{2}$/, date);
    assert.ok(day.off === true || /^\d{4}-\d{2}-\d{2}$/.test(day.as ?? ''), `${date} 需要 off 或 as`);
    if (day.as) assert.ok(!days[day.as]?.as, `${date} 补的那天 ${day.as} 不能再调休`);
  }
});
