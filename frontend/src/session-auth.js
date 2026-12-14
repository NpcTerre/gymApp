// Estado de la sesión (login) en el móvil. Sólo se guarda quién eres, nunca el
// token: ése va en una cookie HttpOnly que JavaScript no puede leer.
//
// Offline primero: si ya entraste alguna vez, la app abre directamente con lo
// guardado, aunque no haya red. Sólo se pide el login cuando el servidor dice
// 401 (sesión caducada o cerrada); lo apuntado mientras tanto sigue en la cola.
import { useCallback, useEffect, useState } from 'preact/hooks';
import { AUTH_REQUIRED, logout as apiLogout, me } from './api.js';
import { clearAll, load, save } from './storage.js';

const who = (info) => ({
  username: info.username, displayName: info.displayName, demo: info.demo, admin: !!info.admin,
});

/** Borra del móvil todo lo de la sesión: lo guardado y las respuestas de la API en caché. */
async function wipeLocalData() {
  clearAll();
  if (globalThis.caches) {
    // las respuestas de la API guardadas por el service worker para verlas offline
    for (const name of await caches.keys()) {
      const cache = await caches.open(name);
      for (const req of await cache.keys()) {
        if (new URL(req.url).pathname.startsWith('/api/')) await cache.delete(req);
      }
    }
  }
}

export function useAuth() {
  const [user, setUser] = useState(() => load('auth', null));
  const [expired, setExpired] = useState(false);

  useEffect(() => {
    const onRequired = () => setExpired(true);
    globalThis.addEventListener(AUTH_REQUIRED, onRequired);
    return () => globalThis.removeEventListener(AUTH_REQUIRED, onRequired);
  }, []);

  // Al abrir con red: comprobar la sesión (y renovarla si tiene más de un día)
  useEffect(() => {
    if (!user || !navigator.onLine) return;
    me().then((info) => {
      const next = who(info);
      save('auth', next);
      if (next.admin !== user.admin) setUser(next);
    }).catch(() => { /* 401 ya lo gestiona el evento; sin red, seguimos */ });
  }, [user?.username]);

  const loggedIn = useCallback(async (info) => {
    const next = who(info);
    const previous = load('auth', null);
    if (previous && previous.username !== next.username) {
      // Entra otra persona en este móvil (p. ej. tras caducar la sesión): que no
      // vea lo de la anterior ni se le envíen cambios pendientes que no son suyos.
      await wipeLocalData();
      save('auth', next);
      location.reload();
      return;
    }
    save('auth', next);
    setUser(next);
    setExpired(false);
  }, []);

  const logout = useCallback(async () => {
    try { await apiLogout(); } catch { /* sin red: igualmente se borra todo del móvil */ }
    await wipeLocalData();
    location.reload();
  }, []);

  return { user, expired, loggedIn, logout, needsLogin: !user || expired };
}
