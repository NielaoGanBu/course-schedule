const levels = { stable: '稳定', beta: '测试中', experimental: '实验性' };
const systems = ['usst_server', 'local', 'zhengfang', 'eams', 'qiangzhi', 'urp', 'timetableplus'];

function check(ok) {
  if (!ok) throw new Error('学校配置无效，请核对 schools.json');
}

const nonempty = (s) => typeof s === 'string' && s.trim().length > 0;
const unique = (a) => Array.isArray(a) && new Set(a).size === a.length;

export function validateCatalog({ schemaVersion, schools }) {
  check(schemaVersion === 1 && Array.isArray(schools));
  const ids = new Set();
  for (const s of schools) {
    check(nonempty(s.id) && /^[a-z][a-z0-9-]*$/.test(s.id) && !ids.has(s.id));
    ids.add(s.id);
    check(nonempty(s.name) && nonempty(s.shortName) && nonempty(s.note));
    check(systems.includes(s.system) && Object.hasOwn(levels, s.level) && typeof s.custom === 'boolean');
    check(!('variant' in s) || nonempty(s.variant));
    check(unique(s.platforms) && s.platforms.length && s.platforms.every((p) => ['android', 'web'].includes(p)));
    check(typeof s.webHow === 'string' && (!s.platforms.includes('web') || nonempty(s.webHow)));
    check((s.id === 'usst') === (s.system === 'usst_server') && (s.id === 'local') === (s.system === 'local'));
    if (s.id === 'usst') check(s.platforms.length === 1 && s.platforms[0] === 'android');
    const hosts = 'allowedHosts' in s ? s.allowedHosts : [];
    check(unique(hosts) && hosts.every((h) => typeof h === 'string' && /^[a-z0-9.-]+$/.test(h) && new URL('https://' + h).hostname === h));
    for (const url of [s.entryUrl, s.base]) {
      if (s.custom || ['local', 'usst_server'].includes(s.system)) { check(url === ''); continue; }
      check(nonempty(url) && /^https:\/\/[^\s#]+$/.test(url));
      const u = new URL(url);
      check(u.hostname && !u.username && !u.password && (!hosts.length || hosts.includes(u.hostname)));
    }
    check(s.termCodes && typeof s.termCodes === 'object' && !Array.isArray(s.termCodes) && Object.keys(s.termCodes).length);
    for (const [code, index] of Object.entries(s.termCodes)) {
      check(/^[A-Za-z0-9_-]{1,24}$/.test(code) && [1, 2, 3].includes(index));
    }
  }
  check(ids.has('usst'));
  return schools;
}

// 保留书签、页面和旧解析器使用的字段名。
export function schoolsForWeb(catalog) {
  return validateCatalog(catalog).filter((s) => s.platforms.includes('web')).map((s) => ({
    ...s, short: s.shortName, sys: s.system, entry: s.entryUrl, terms: s.termCodes, how: s.webHow, level: levels[s.level],
  }));
}
