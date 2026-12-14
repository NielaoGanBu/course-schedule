import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { validateCatalog } from '../web/multi/catalog.mjs';
import { SCHOOLS } from '../web/multi/parsers.mjs';

const json = (path) => JSON.parse(readFileSync(new URL(path, import.meta.url), 'utf8'));
const catalog = json('../web/multi/schools.json');

test('共享学校配置按平台筛选，保留上理、通用入口和本地导入', () => {
  const rows = validateCatalog(catalog);
  assert.deepEqual(SCHOOLS.map((s) => s.id), rows.filter((s) => s.platforms.includes('web')).map((s) => s.id));
  assert.deepEqual(rows.find((s) => s.id === 'usst').platforms, ['android']);
  for (const id of ['custom-zf', 'custom-eams', 'custom-qz', 'custom-urp', 'local']) {
    assert.ok(SCHOOLS.some((s) => s.id === id && s.platforms.includes('android')));
  }
});

test('共享学校配置拒绝缺字段、重复 ID、无效地址、平台和学期码', () => {
  for (const { key, value } of json('./fixtures/multi-school/catalog-invalid.json')) {
    const sample = structuredClone(catalog);
    sample.schools.find((s) => s.id === 'shu')[key] = value;
    assert.throws(() => validateCatalog(sample), key);
  }
  for (const key of ['id', 'name', 'shortName', 'level', 'system', 'base', 'entryUrl', 'termCodes', 'note', 'webHow', 'platforms', 'custom']) {
    const sample = structuredClone(catalog);
    delete sample.schools[0][key];
    assert.throws(() => validateCatalog(sample), key);
  }
});
