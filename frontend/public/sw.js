// Service worker escrito a mano (unas 60 líneas, sin Workbox) para que se
// pueda explicar entero:
//  - La app (HTML, JS, CSS, iconos) se guarda en caché: abre sin conexión.
//  - Las lecturas de la API (GET) van primero a la red y, si no hay, a la
//    última respuesta guardada: el historial y las gráficas se ven offline.
//    Salvo /api/auth/*: la sesión siempre se pregunta al servidor. Al cerrar
//    sesión la app borra estas respuestas guardadas.
//  - Las escrituras (PUT/POST/DELETE) no pasan por aquí: las gestiona la cola
//    de la app (src/outbox.js), que reintenta cuando vuelve la conexión.
const VERSION = 'gymapp-v2';
const APP_SHELL = ['/', '/index.html', '/manifest.webmanifest', '/icon.svg', '/icon-192.png', '/icon-512.png'];

// Los JS/CSS llevan un hash en el nombre que cambia en cada build, así que se
// leen del propio index.html en vez de escribirlos aquí.
async function precache() {
  const cache = await caches.open(VERSION);
  await cache.addAll(APP_SHELL);
  const html = await (await cache.match('/index.html')).text();
  const assets = [...html.matchAll(/(?:src|href)="(\/assets\/[^"]+)"/g)].map((m) => m[1]);
  await cache.addAll(assets);
}

self.addEventListener('install', (event) => {
  event.waitUntil(precache().then(() => self.skipWaiting()));
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== VERSION).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  );
});

async function networkFirst(request, fallbackUrl) {
  const cache = await caches.open(VERSION);
  try {
    const response = await fetch(request);
    if (response.ok) cache.put(fallbackUrl ?? request, response.clone());
    return response;
  } catch (err) {
    const cached = await cache.match(fallbackUrl ?? request, { ignoreVary: true });
    if (cached) return cached;
    throw err;
  }
}

async function cacheFirst(request) {
  const cache = await caches.open(VERSION);
  const cached = await cache.match(request, { ignoreVary: true });
  if (cached) return cached;
  const response = await fetch(request);
  if (response.ok) cache.put(request, response.clone());
  return response;
}

self.addEventListener('fetch', (event) => {
  const { request } = event;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);

  if (request.mode === 'navigate') {
    // siempre la última versión si hay red; si no, la guardada
    event.respondWith(networkFirst(request, '/index.html'));
  } else if (url.pathname.startsWith('/api/auth/')) {
    // la sesión nunca se sirve de caché: siempre al servidor
    return;
  } else if (url.pathname.startsWith('/api/')) {
    event.respondWith(networkFirst(request));
  } else if (url.origin === self.location.origin) {
    // /assets/* lleva hash en el nombre: si existe en caché, es exactamente ese
    event.respondWith(cacheFirst(request));
  }
});
