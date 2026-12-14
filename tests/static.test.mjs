import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import { server } from '../src/server.mjs';

let base;
before(async () => {
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${server.address().port}`;
});
after(() => server.close());

const get = (path) => fetch(base + path, { redirect: 'manual' });

test('目录少写结尾斜杠：跳到带斜杠的地址', async () => {
  const res = await get('/s');
  assert.equal(res.status, 301);
  assert.equal(res.headers.get('location'), '/s/');
});

test('跳转保留查询参数', async () => {
  const res = await get('/s?from=link');
  assert.equal(res.status, 301);
  assert.equal(res.headers.get('location'), '/s/?from=link');
});

test('双斜杠开头不会跳去别的站', async () => {
  const res = await get('/%2Fs'); // 解码后是 //s
  assert.equal(res.status, 301);
  assert.equal(res.headers.get('location'), '/s/');
});

test('带斜杠的目录照常返回 index.html', async () => {
  const res = await get('/s/');
  assert.equal(res.status, 200);
  assert.match(res.headers.get('content-type'), /text\/html/);
});

test('没有 index.html 的目录和不存在的路径仍是 404', async () => {
  assert.equal((await get('/icons')).status, 404);
  assert.equal((await get('/no-such-page')).status, 404);
  assert.equal((await get('/../etc/passwd')).status, 404);
});

test('多校目录提供同源配置、离线解析模块与 UTF-8 CSV 模板', async () => {
  const catalog = await get('/multi/schools.json');
  assert.match(catalog.headers.get('content-type'), /application\/json/);
  assert.equal((await catalog.json()).schemaVersion, 1);
  for (const file of ['catalog.mjs', 'local.mjs']) {
    assert.match((await get('/multi/' + file)).headers.get('content-type'), /text\/javascript/);
  }
  const template = await get('/multi/template.csv');
  assert.match(template.headers.get('content-type'), /text\/csv; charset=utf-8/);
  assert.match(await template.text(), /^课程名,星期,开始节次,结束节次,周次/);
});
