import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { parseLocal, MAX_FILE_BYTES } from '../web/multi/local.mjs';
import { ParseError, parsePayload, schoolById } from '../web/multi/parsers.mjs';

const fixture = (file) => readFileSync(new URL('./fixtures/multi-school/' + file, import.meta.url), 'utf8');
const today = new Date(2026, 8, 14);
const local = schoolById('local');
const forbidden = /cookie|password|ticket|studentId|学号|姓名|https?:\/\/|ignored-private/i;

for (const { school, input, expected } of JSON.parse(fixture('cases.json'))) {
  test('共享课表样本 ' + input, () => {
    const text = fixture(input);
    const entry = schoolById(school);
    assert.doesNotMatch(text + JSON.stringify(expected), forbidden);
    const payload = input.endsWith('.json') ? JSON.parse(text) : null;
    if (entry.system === 'urp') payload.sys = 'urp';
    if (payload) assert.equal(payload.sys, entry.system);
    const { data } = payload ? parsePayload(entry, payload, today) : parseLocal(entry, text, today);
    if (entry.system === 'urp') {
      const localResult = parseLocal(entry, text, today);
      assert.equal(localResult.data.source, 'JSON');
      assert.deepEqual(localResult.data.courses, data.courses);
      assert.doesNotMatch(JSON.stringify(localResult), /fixture-student|studentName|studentNumber/);
    }
    assert.equal(data.school, school);
    assert.ok(data.scheduleId);
    assert.doesNotMatch(JSON.stringify(data), forbidden);
    if (!payload) assert.equal(data.source, input.endsWith('.csv') ? 'CSV' : 'HTML');
    const { term, rawTermCode, periods, calendar, periodSource } = data;
    const courses = data.courses.map((c) => Object.fromEntries(
      Object.entries(c).filter(([key, value]) => key !== 'weeksText' && value !== ''),
    ));
    assert.deepEqual({ term, rawTermCode, periods, calendar, periodSource, courses }, expected);
  });
}

test('本地导入拒绝空结果、登录页和无课表的动态网页', () => {
  for (const source of ['', 'name,day,start,end,weeks', '<script>{"kbList":[]}</script>',
    '<title>登录</title>' + fixture('table.html'), '<input type=password>' + fixture('eams.html'),
    '<html><main>加载中</main></html>']) {
    assert.throws(() => parseLocal(local, source), ParseError);
  }
});

test('CSV 严格检查格式、日期、节次、周次和字节上限', () => {
  for (const row of ['Math,1,1,2', '"Math,1,1,2,1', 'Math,8,1,2,1', 'Math,monkey,1,2,1',
    'Math,1,0,1,1', 'Math,1,2,1,1', 'Math,1,1,2,-1', 'Math,1,1,2,1、x', 'Math,1,1,2,1-99999999999']) {
    assert.throws(() => parseLocal(local, 'name,day,start,end,weeks\n' + row), ParseError);
  }
  assert.throws(() => parseLocal(local, '中'.repeat(MAX_FILE_BYTES / 2)), /文件过大/);
});

test('下载模板可直接预览，重复导入独立，文件原文与无关属性不进入结果', () => {
  const text = readFileSync(new URL('../web/multi/template.csv', import.meta.url), 'utf8');
  const first = parseLocal(local, text).data;
  assert.equal(first.courses.length, 2);
  assert.notEqual(first.scheduleId, parseLocal(local, text).data.scheduleId);
  const html = '<script>throw Error("ignored-private")</script><p>ignored-private</p>' + fixture('table.html');
  assert.doesNotMatch(JSON.stringify(parseLocal(local, html)), forbidden);
});

test('网页粘贴、选文件均须预览确认，取消或错误保留旧课表', async (t) => {
  // 按真实页面 ID 绑定事件，存储使用内存副本，不需要浏览器权限。
  const html = readFileSync(new URL('../web/multi/index.html', import.meta.url), 'utf8');
  const element = () => ({
    value: '', append() {}, replaceChildren() {}, removeAttribute() {},
    addEventListener(event, handler) { this[event] = handler; },
  });
  const elements = Object.fromEntries([...html.matchAll(/\bid="([^"]+)"/g)].map((m) => [m[1], element()]));
  const storage = new Map([['kb-multi:school', 'local']]);
  const key = 'kb-multi:schedule';
  for (const [name, value] of Object.entries({
    document: { getElementById: (id) => elements[id], createElement: element },
    window: { scrollTo() {} }, location: { hash: '', origin: 'https://example.org', pathname: '/multi/' },
    localStorage: { getItem: (k) => storage.get(k), setItem: (k, v) => storage.set(k, v) },
    fetch: async (path) => { assert.equal(path, 'grab.js'); return new Response(''); },
  })) {
    const saved = Object.getOwnPropertyDescriptor(globalThis, name);
    Object.defineProperty(globalThis, name, { value, configurable: true });
    t.after(() => { if (saved) Object.defineProperty(globalThis, name, saved); else delete globalThis[name]; });
  }
  await import('../web/multi/multi.mjs');
  elements['local-csv'].value = fixture('english.csv');
  await elements['local-preview'].click();
  assert.equal(elements['view-confirm'].hidden, false);
  assert.match(elements['confirm-sum'].textContent, /作息待确认/);
  assert.ok(!storage.has(key));
  elements.save.click();
  const saved = storage.get(key);
  assert.equal(JSON.parse(saved).data.source, 'CSV');
  elements.reimport.click();
  const choose = (content) => elements['local-file'].change({
    target: { files: [new File([content], 'ignored-private.html')] },
  });
  await choose('<title>登录</title>' + fixture('table.html'));
  assert.equal(elements['local-error'].hidden, false);
  assert.equal(storage.get(key), saved);
  await choose(fixture('table.html'));
  assert.equal(elements['view-confirm'].hidden, false);
  elements.back.click();
  assert.equal(storage.get(key), saved);
  elements.reimport.click();
  elements['local-csv'].value = fixture('urp.json');
  await elements['local-preview'].click();
  assert.equal(elements['view-confirm'].hidden, false);
  assert.equal(storage.get(key), saved);
  elements.save.click();
  assert.equal(JSON.parse(storage.get(key)).data.source, 'JSON');
  assert.doesNotMatch(JSON.stringify([...storage]), /ignored-private|fixture-student|studentNumber|studentName/);
});
