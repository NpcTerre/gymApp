// Estado de la app y sincronización. Un único hook (useAppState) que guardan
// los componentes: borrador de la sesión, historial, catálogo y la cola offline.
import { useCallback, useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { apiGet, sendOp } from './api.js';
import { createOutbox } from './outbox.js';
import { normalize } from './search.js';
import { doneCount, msUntilAutoClose, sessionEnd, toPayload } from './session.js';
import { load, save } from './storage.js';

const HISTORY_SIZE = 60;

function usePersistentState(key, initial) {
  const [value, setValue] = useState(() => load(key, initial));
  useEffect(() => save(key, value), [key, value]);
  return [value, setValue];
}

/**
 * Sesiones del servidor + las locales que aún no han llegado, por id, la más reciente primero.
 * Las de `deletedIds` (borradas en el móvil, a falta de enviar el borrado) no aparecen.
 */
export function mergeHistory(server, local, pendingKeys, deletedIds = new Set()) {
  const byId = new Map(server.filter((s) => !deletedIds.has(s.id)).map((s) => [s.id, s]));
  const fromLocal = new Set();
  for (const s of local) {
    if (fromLocal.has(s.id) || deletedIds.has(s.id)) continue; // en la lista local manda la primera (la más nueva)
    if (!byId.has(s.id) || pendingKeys.has(`session:${s.id}`)) {
      byId.set(s.id, s);
      fromLocal.add(s.id);
    }
  }
  return [...byId.values()]
    .filter((s) => s.exercises.length > 0)
    .sort((a, b) => (a.startedAt < b.startedAt ? 1 : -1))
    .slice(0, HISTORY_SIZE);
}

/** Ids de sesiones con un borrado en la cola todavía sin enviar. */
export function pendingDeletes(ops) {
  return new Set(ops
    .filter((o) => o.method === 'DELETE' && o.key.startsWith('session:'))
    .map((o) => o.key.slice('session:'.length)));
}

export function useAppState() {
  const [draft, setDraft] = usePersistentState('draft', null);
  // Aviso de que la última sesión se cerró sola: { label, startedAt, endedAt, saved }
  const [autoClosed, setAutoClosed] = usePersistentState('autoClosed', null);
  const [history, setHistory] = usePersistentState('history', []);
  const [catalog, setCatalog] = usePersistentState('catalog', []);
  const [online, setOnline] = useState(() => navigator.onLine);
  const [sync, setSync] = useState({ pending: 0, failed: [] });
  // Pidiendo datos al servidor (en el plan gratuito puede tardar ~1 min si estaba dormido)
  const [loading, setLoading] = useState(false);

  const outbox = useMemo(
    () => createOutbox({ send: sendOp, onChange: (s) => setSync(s) }),
    [],
  );
  useEffect(() => setSync(outbox.snapshot()), [outbox]);

  const historyRef = useRef(history);
  historyRef.current = history;

  const refresh = useCallback(async () => {
    setLoading(true);
    try {
      await outbox.flush();
      const [sessions, cat] = await Promise.all([
        apiGet(`/api/sessions?limit=${HISTORY_SIZE}`),
        apiGet('/api/exercises/catalog'),
      ]);
      const { ops } = outbox.snapshot();
      const pendingKeys = new Set(ops.map((o) => o.key));
      setHistory(mergeHistory(sessions, historyRef.current, pendingKeys, pendingDeletes(ops)));
      setCatalog(cat);
    } catch {
      // sin conexión: seguimos con lo guardado
    } finally {
      setLoading(false);
    }
  }, [outbox]);

  useEffect(() => {
    refresh();
    const goOnline = () => { setOnline(true); refresh(); };
    const goOffline = () => setOnline(false);
    const onVisible = () => document.visibilityState === 'visible' && outbox.flush();
    window.addEventListener('online', goOnline);
    window.addEventListener('offline', goOffline);
    document.addEventListener('visibilitychange', onVisible);
    const timer = setInterval(() => outbox.flush(), 30_000);
    return () => {
      window.removeEventListener('online', goOnline);
      window.removeEventListener('offline', goOffline);
      document.removeEventListener('visibilitychange', onVisible);
      clearInterval(timer);
    };
  }, [refresh, outbox]);

  /** Guarda la sesión en curso en la cola (PUT idempotente de la sesión completa). */
  const queueSession = useCallback((session) => {
    outbox.enqueue({
      key: `session:${session.id}`,
      method: 'PUT',
      path: `/api/sessions/${session.id}`,
      body: toPayload(session),
    });
    outbox.flush();
  }, [outbox]);

  // Cada cambio del borrador con algo apuntado se encola (se fusiona con el
  // anterior, así que la cola guarda sólo la última versión de la sesión).
  const queuedIds = useRef(new Set());
  useEffect(() => {
    if (!draft) return;
    if (doneCount(draft) > 0 || queuedIds.current.has(draft.id)) {
      queuedIds.current.add(draft.id);
      queueSession(draft);
    }
  }, [draft, queueSession]);

  const finishDraft = useCallback((extra) => {
    if (!draft) return;
    const finished = { ...draft, ...extra, endedAt: sessionEnd(draft) };
    queueSession(finished);
    const payload = toPayload(finished);
    const names = new Map(finished.exercises.map((e) => [e.id, e.exerciseName]));
    const local = {
      ...payload,
      exercises: payload.exercises.map((e) => ({ ...e, exerciseName: names.get(e.id) })),
    };
    setHistory((h) => mergeHistory([], [local, ...h], new Set([`session:${local.id}`])));
    setDraft(null);
  }, [draft, queueSession]);

  const discardDraft = useCallback(() => {
    if (!draft) return;
    if (queuedIds.current.has(draft.id) || doneCount(draft) > 0) {
      // si ya se había enviado algo, se borra; sustituye al PUT pendiente
      outbox.enqueue({ key: `session:${draft.id}`, method: 'DELETE', path: `/api/sessions/${draft.id}` });
      outbox.flush();
    }
    setHistory((h) => h.filter((s) => s.id !== draft.id));
    setDraft(null);
  }, [draft, outbox]);

  // Sesión olvidada: a las 3 horas se cierra sola con lo apuntado (o se descarta
  // si no hay nada). Con el móvil bloqueado los temporizadores se paran, así que
  // también se comprueba al abrir la app y al volver a ella.
  useEffect(() => {
    if (!draft) return undefined;
    const closeIfOverdue = () => {
      if (msUntilAutoClose(draft) > 0) return;
      const saved = doneCount(draft) > 0;
      setAutoClosed({ label: draft.label, startedAt: draft.startedAt, endedAt: sessionEnd(draft), saved });
      if (saved) finishDraft();
      else discardDraft();
    };
    closeIfOverdue();
    const timer = setTimeout(closeIfOverdue, msUntilAutoClose(draft));
    document.addEventListener('visibilitychange', closeIfOverdue);
    return () => {
      clearTimeout(timer);
      document.removeEventListener('visibilitychange', closeIfOverdue);
    };
  }, [draft, finishDraft, discardDraft]);

  /** Borra un entrenamiento ya terminado (también sin red: el borrado se envía al volver). */
  const deleteSession = useCallback((id) => {
    // sustituye a un PUT pendiente de esa misma sesión, si lo hubiera
    outbox.enqueue({ key: `session:${id}`, method: 'DELETE', path: `/api/sessions/${id}` });
    outbox.flush();
    setHistory((h) => h.filter((s) => s.id !== id));
  }, [outbox]);

  /** El usuario confirma que "texto" es ese ejercicio: alias aprendido (también sin red). */
  const learnAlias = useCallback((exerciseId, text) => {
    const alias = text?.trim();
    if (!alias) return;
    outbox.enqueue({
      key: `alias:${normalize(alias)}`,
      method: 'POST',
      path: `/api/exercises/${exerciseId}/aliases`,
      body: { alias },
    });
    outbox.flush();
    setCatalog((cat) => cat.map((e) => (e.exerciseId === exerciseId
      ? { ...e, aliases: [...new Set([...(e.aliases ?? []), alias])] }
      : e)));
  }, [outbox]);

  /** Encola cualquier otra operación (p. ej. medidas corporales) y la intenta enviar. */
  const queue = useCallback((op) => {
    outbox.enqueue(op);
    outbox.flush();
  }, [outbox]);

  return {
    autoClosed, dismissAutoClosed: () => setAutoClosed(null),
    draft, setDraft, finishDraft, discardDraft, deleteSession, queue,
    history, catalog, online, sync, loading, learnAlias, refresh,
    dismissFailed: outbox.dismissFailed,
  };
}
