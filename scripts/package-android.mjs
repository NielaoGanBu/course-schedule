import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { readFile, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const [buildTools] = process.argv.slice(2);
if (!buildTools) throw new Error('用法：npm run package:android -- <Android SDK build-tools 目录>');

const apk = fileURLToPath(new URL('../android/app/build/outputs/apk/release/app-release.apk', import.meta.url));
const downloads = new URL('../web/download/', import.meta.url);
execFileSync(join(buildTools, 'apksigner'), ['verify', apk], { stdio: 'inherit' });
const badging = execFileSync(join(buildTools, 'aapt2'), ['dump', 'badging', apk], { encoding: 'utf8' });
const match = /^package: name='top\.nyqking\.kb' versionCode='([1-9][0-9]*)' versionName='([0-9]+(?:\.[0-9]+){1,3})'/m.exec(badging);
if (!match) throw new Error('正式包的包名或版本格式不正确');

const [, code, versionName] = match;
const bytes = await readFile(apk);
const versionCode = Number(code);
const size = bytes.length;
const sha256 = createHash('sha256').update(bytes).digest('hex');
const name = `usst-kb-${versionName}.apk`;
await writeFile(new URL(name, downloads), bytes);
await writeFile(new URL('latest.json', downloads), `${JSON.stringify({ versionCode, versionName, size, sha256 }, null, 2)}\n`);
console.log(`已打包 ${name}（${size} 字节）`);
