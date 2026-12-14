// Acceso a la API de Spring Boot. Por defecto en el mismo dominio (/api);
// VITE_API_URL permite servir la PWA desde otro sitio (entonces hace falta
// APP_CORS_ORIGINS en el backend).
//
// La sesión va en una cookie HttpOnly que pone el servidor al entrar: este
// código nunca ve el token, el navegador lo manda solo. Si el servidor
// responde 401 (sesión caducada), se avisa a la app para que pida login.
const BASE = (import.meta.env?.VITE_API_URL ?? '').replace(/\/$/, '');

export const AUTH_REQUIRED = 'gym:auth-required';

export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

function check401(res) {
  if (res.status === 401) globalThis.dispatchEvent?.(new Event(AUTH_REQUIRED));
  return res;
}

async function errorFrom(res, fallback) {
  try {
    const body = await res.json();
    if (body?.message) return new ApiError(res.status, body.message);
  } catch { /* sin cuerpo JSON */ }
  return new ApiError(res.status, fallback);
}

export async function apiGet(path) {
  const res = check401(await fetch(BASE + path, { headers: { Accept: 'application/json' } }));
  if (!res.ok) throw new ApiError(res.status, `GET ${path}: ${res.status}`);
  return res.json();
}

export async function apiPost(path, body) {
  const res = check401(await fetch(BASE + path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify(body),
  }));
  if (!res.ok) throw new ApiError(res.status, `POST ${path}: ${res.status}`);
  return res.status === 204 ? null : res.json();
}

async function send(method, path, body) {
  const res = check401(await fetch(BASE + path, {
    method,
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: body == null ? undefined : JSON.stringify(body),
  }));
  if (!res.ok) throw await errorFrom(res, `${method} ${path}: ${res.status}`);
  return res.status === 204 ? null : res.json();
}

export const apiPut = (path, body) => send('PUT', path, body);
export const apiDelete = (path) => send('DELETE', path);

/** Envía una operación de la cola offline. Devuelve la Response (la cola mira el status). */
export async function sendOp(op) {
  return check401(await fetch(BASE + op.path, {
    method: op.method,
    headers: { 'Content-Type': 'application/json' },
    body: op.body == null ? undefined : JSON.stringify(op.body),
  }));
}

// --- Sesión -----------------------------------------------------------------

/** Público: si es la demo, trae las credenciales de prueba para rellenar el formulario. */
export async function authInfo() {
  const res = await fetch(`${BASE}/api/auth/info`, { headers: { Accept: 'application/json' } });
  return res.ok ? res.json() : { demo: false };
}

export async function login(username, password) {
  const res = await fetch(`${BASE}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify({ username, password }),
  });
  if (!res.ok) throw await errorFrom(res, res.status === 401 ? 'Usuario o contraseña incorrectos' : `Error ${res.status}`);
  return res.json();
}

/** Comprueba la sesión y, si tiene más de un día, el servidor la renueva. */
export async function me() {
  const res = check401(await fetch(`${BASE}/api/auth/me`, { headers: { Accept: 'application/json' } }));
  if (!res.ok) throw new ApiError(res.status, `GET /api/auth/me: ${res.status}`);
  return res.json();
}

export async function logout() {
  await fetch(`${BASE}/api/auth/logout`, { method: 'POST' });
}

/** Cambiar la propia contraseña (cuentas creadas desde la app). */
export const changePassword = (currentPassword, newPassword) =>
  send('POST', '/api/auth/password', { currentPassword, newPassword });

// --- Cuentas (sólo el propietario) -----------------------------------------

export const listUsers = () => send('GET', '/api/users');
export const createUser = (username, displayName, password) =>
  send('POST', '/api/users', { username, displayName, password });
export const resetUserPassword = (id, password) => send('PUT', `/api/users/${id}/password`, { password });

// --- Importar notas antiguas -----------------------------------------------

/** notes: [{name, text}]. Devuelve lo que se ha entendido sin guardar nada. */
export const previewNotesImport = (notes, year) =>
  send('POST', '/api/import/notes/preview', { notes, year: year || null });
/** decisions: [{key, exerciseId} | {key, ignore: true}] */
export const importNotes = (notes, year, decisions, zone) =>
  send('POST', '/api/import/notes', { notes, year: year || null, decisions, zone });
export const countImportedNotes = () => send('GET', '/api/import/notes');
export const undoNotesImport = () => send('DELETE', '/api/import/notes');
