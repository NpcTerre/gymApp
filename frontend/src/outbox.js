// Cola de envíos pendientes (offline primero).
//
// Cada cambio se guarda aquí antes de intentar mandarlo. Las operaciones con
// la misma clave se fusionan: si apuntas 5 series sin cobertura, sólo queda
// el último PUT de la sesión completa, porque el endpoint es idempotente y
// sustituye la sesión entera.
//
// Reglas al vaciar la cola, en orden:
//   2xx          -> se quita de la cola
//   4xx          -> error del dato, no de la red: pasa a "failed" para que se vea
//                   y no bloquea al resto (salvo 408/429, que se reintentan)
//   401/403      -> sesión caducada: no es culpa del dato. Se para y se
//                   conserva todo hasta volver a entrar
//   5xx o sin red -> se para y se reintenta más tarde, conservando el orden
import { load, save } from './storage.js';

const RETRYABLE_4XX = new Set([401, 403, 408, 429]);

export function createOutbox({ send, storageKey = 'outbox', onChange = () => {} }) {
  let state = load(storageKey, { ops: [], failed: [], seq: 0 });
  let flushing = null;

  function persist() {
    save(storageKey, state);
    onChange(snapshot());
  }

  function snapshot() {
    return { pending: state.ops.length, ops: state.ops, failed: state.failed };
  }

  /** @param op {key, method, path, body, label?} */
  function enqueue(op) {
    const entry = { ...op, seq: ++state.seq, queuedAt: new Date().toISOString() };
    const i = state.ops.findIndex((o) => o.key === op.key);
    if (i === -1) state.ops = [...state.ops, entry];
    else state.ops = state.ops.map((o, j) => (j === i ? entry : o));
    persist();
  }

  async function runFlush() {
    while (state.ops.length) {
      const op = state.ops[0];
      let status;
      try {
        status = (await send(op)).status;
      } catch {
        return snapshot(); // sin red: se reintenta luego
      }
      if (status >= 200 && status < 300) {
        // se quita por seq: si mientras tanto llegó una versión más nueva, se queda
        state.ops = state.ops.filter((o) => o.seq !== op.seq);
        persist();
      } else if (status >= 400 && status < 500 && !RETRYABLE_4XX.has(status)) {
        state.ops = state.ops.filter((o) => o.seq !== op.seq);
        state.failed = [...state.failed, { ...op, status, failedAt: new Date().toISOString() }].slice(-20);
        persist();
      } else {
        return snapshot();
      }
    }
    return snapshot();
  }

  function flush() {
    if (!flushing) {
      flushing = runFlush().finally(() => {
        flushing = null;
      });
    }
    return flushing;
  }

  function dismissFailed() {
    state.failed = [];
    persist();
  }

  return { enqueue, flush, snapshot, dismissFailed };
}
