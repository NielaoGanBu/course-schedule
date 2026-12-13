// 仅管理应用静态资源。个人 API 和下载文件不进入缓存。
const CACHE = 'usst-kb-v6';
const SHELL = ['./', 'index.html', 'style.css', 'app.js', 'study.mjs', 'schedule-update.mjs', 'schedule-store.mjs', 'gpa.mjs', 'tools.mjs', 'icon.svg', 'calendar.json',
  'manifest.webmanifest', 'icons/icon-192.png', 's/', 's/s.css', 's/codec.mjs', 's/viewer.mjs'];

self.addEventListener('install', event => {
  event.waitUntil(caches.open(CACHE).then(cache => cache.addAll(SHELL)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', event => {
  event.waitUntil((async () => {
    for (const key of await caches.keys()) {
      if (key.startsWith('usst-kb-') && key !== CACHE) await caches.delete(key);
    }
    await self.clients.claim();
  })());
});

self.addEventListener('fetch', event => {
  const req = event.request;
  const url = new URL(req.url);
  if (req.method !== 'GET' || url.origin !== location.origin ||
      url.pathname.includes('/api/') || url.pathname.includes('/download/')) return;

  const cache = caches.open(CACHE);
  const key = url.origin + url.pathname;
  const network = fetch(req);
  event.waitUntil(network.then(async res => {
    if (res.ok && res.status === 200) {
      const copy = res.clone();
      await (await cache).put(key, copy);
    }
  }).catch(() => {}));
  event.respondWith((async () => {
    const cached = await (await cache).match(key);
    if (!cached) return network;
    try {
      const res = await Promise.race([network, new Promise(resolve => setTimeout(resolve, 1200))]);
      return !res || res.status >= 500 ? cached : res;
    } catch {
      return cached;
    }
  })());
});
