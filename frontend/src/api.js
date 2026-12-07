// Acceso a la API de Spring Boot. Por defecto en el mismo dominio (/api);
// VITE_API_URL permite servir la PWA desde otro sitio (entonces hace falta
// APP_CORS_ORIGINS en el backend).
const BASE = (import.meta.env?.VITE_API_URL ?? '').replace(/\/$/, '');

export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

export async function apiGet(path) {
  const res = await fetch(BASE + path, { headers: { Accept: 'application/json' } });
  if (!res.ok) throw new ApiError(res.status, `GET ${path}: ${res.status}`);
  return res.json();
}

export async function apiPost(path, body) {
  const res = await fetch(BASE + path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify(body),
  });
  if (!res.ok) throw new ApiError(res.status, `POST ${path}: ${res.status}`);
  return res.status === 204 ? null : res.json();
}

/** Envía una operación de la cola offline. Devuelve la Response (la cola mira el status). */
export function sendOp(op) {
  return fetch(BASE + op.path, {
    method: op.method,
    headers: { 'Content-Type': 'application/json' },
    body: op.body == null ? undefined : JSON.stringify(op.body),
  });
}
