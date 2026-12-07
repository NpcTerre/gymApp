// Persistencia local mínima. localStorage basta: una sesión ocupa unos pocos KB
// y así el código es síncrono y fácil de seguir. Todo va con prefijo "gym.".
const PREFIX = 'gym.';

export function load(key, fallback) {
  try {
    const raw = globalThis.localStorage?.getItem(PREFIX + key);
    return raw == null ? fallback : JSON.parse(raw);
  } catch {
    return fallback;
  }
}

export function save(key, value) {
  if (value === undefined || value === null) {
    globalThis.localStorage?.removeItem(PREFIX + key);
  } else {
    globalThis.localStorage?.setItem(PREFIX + key, JSON.stringify(value));
  }
}
