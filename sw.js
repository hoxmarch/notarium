const CACHE_NAME = 'notarium-pwa-v1';
const APP_SHELL = [
  './',
  './index.html',
  './notarium-web.html',
  './manifest.webmanifest',
  './Notarium.png'
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(APP_SHELL)).catch(() => {})
  );
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    )
  );
  self.clients.claim();
});

self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url);
  // Nikdy necachovat Google OAuth ani Google Drive API požadavky
  if (url.origin !== self.location.origin || event.request.method !== 'GET') {
    return;
  }

  // Network-first pro aktuální verzi z GitHub Pages, s automatickým fallbackem z cache offline
  event.respondWith(
    fetch(event.request)
      .then((resp) => {
        if (resp && resp.ok) {
          const clone = resp.clone();
          caches.open(CACHE_NAME).then((cache) => cache.put(event.request, clone)).catch(() => {});
        }
        return resp;
      })
      .catch(() => caches.match(event.request).then((cached) => cached || caches.match('./index.html')))
  );
});
