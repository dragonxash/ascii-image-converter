/* ASCII 图片转换器 · Service Worker
 * 目标：装到桌面/主屏后离线可用。转换全程本地，SW 只负责缓存静态资源。
 * 缓存策略：
 *   - 导航请求（页面）：network-first，离线回退 index.html —— 保证在线时总能拿到新版本
 *   - 静态资源（js/css/图标/manifest）：stale-while-revalidate —— 秒开且后台更新
 * 注意：本页部署在 GitHub Pages 子路径 /ascii-image-converter/ 下，
 * 所有路径一律相对 self.registration.scope，绝不硬编码根路径。
 */
const CACHE = 'ascii-converter-v1';

// 预缓存清单（相对 scope）。新增文件时记得同步这里并升 CACHE 版本号。
const PRECACHE = [
  './',
  './index.html',
  './styles.css',
  './manifest.json',
  './icon-192.png',
  './icon-512.png',
  './apple-touch-icon.png',
  './js/app.js',
  './js/utils.js',
  './js/core/ansitext.js',
  './js/core/asp.js',
  './js/core/constants.js',
  './js/core/converter.js',
  './js/core/gifencoder.js',
  './js/core/mirage.js',
  './js/core/presets.js',
  './js/core/quantizer.js',
  './js/core/webp.js',
  './js/ui/batch.js',
  './js/ui/dialogs.js',
  './js/ui/disguise.js',
  './js/ui/i18n.js',
  './js/ui/textpreview.js',
];

const scopeUrl = () => new URL(self.registration.scope);

self.addEventListener('install', (e) => {
  e.waitUntil(
    caches.open(CACHE).then((c) =>
      c.addAll(PRECACHE.map((p) => new URL(p, scopeUrl()).toString()))
    ).then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(
        keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))
      ))
      .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return; // 跨域不碰

  if (req.mode === 'navigate') {
    e.respondWith(
      fetch(req).then((res) => {
        const copy = res.clone();
        caches.open(CACHE).then((c) => c.put('./index.html', copy));
        return res;
      }).catch(() =>
        caches.match(new URL('./index.html', scopeUrl()).toString())
          .then((r) => r || Response.error())
      )
    );
    return;
  }

  // 静态资源：命中缓存直接返回，同时后台刷新
  e.respondWith(
    caches.match(req).then((hit) => {
      const network = fetch(req).then((res) => {
        if (res && res.status === 200) {
          const copy = res.clone();
          caches.open(CACHE).then((c) => c.put(req, copy));
        }
        return res;
      }).catch(() => hit || Response.error());
      return hit || network;
    })
  );
});
