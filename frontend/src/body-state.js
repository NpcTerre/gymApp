// Estado de las medidas corporales. Igual que las sesiones: todo se guarda
// primero en el móvil y se envía por la cola offline (PUT idempotente por día).
import { useCallback, useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { apiGet } from './api.js';
import { DEFAULT_SETTINGS, anyDue, mergeMeasurements, reminders } from './body.js';
import { load, save } from './storage.js';

function usePersistentState(key, initial) {
  const [value, setValue] = useState(() => load(key, initial));
  useEffect(() => save(key, value), [key, value]);
  return [value, setValue];
}

const byDay = (a, b) => (a.measuredOn < b.measuredOn ? -1 : 1);

export function useBody(app) {
  // incluye "lápidas" ({measuredOn, deleted: true}) de lo borrado sin conexión
  const [stored, setStored] = usePersistentState('body.measurements', []);
  const [settings, setSettings] = usePersistentState('body.settings', DEFAULT_SETTINGS);
  const [strength, setStrength] = usePersistentState('body.strength', []);

  const storedRef = useRef(stored);
  storedRef.current = stored;
  const opsRef = useRef(app.sync.ops ?? []);
  opsRef.current = app.sync.ops ?? [];

  const refresh = useCallback(async () => {
    try {
      const [server, s, rs] = await Promise.all([
        apiGet('/api/body/measurements?days=3650'),
        apiGet('/api/body/settings'),
        apiGet('/api/body/relative-strength?weeks=26&top=4'),
      ]);
      const pending = new Set(opsRef.current.map((o) => o.key));
      setStored(mergeMeasurements(server, storedRef.current, pending));
      if (!pending.has('body-settings')) setSettings(s);
      setStrength(rs);
    } catch {
      // sin conexión: seguimos con lo guardado
    }
  }, []);

  // al abrir y cada vez que la cola se vacía (lo apuntado ya está en el servidor)
  const idle = app.online && (app.sync.pending ?? 0) === 0;
  useEffect(() => {
    if (idle) refresh();
  }, [idle, refresh]);

  const measurements = useMemo(() => stored.filter((m) => !m.deleted), [stored]);

  const saveMeasurement = useCallback((m) => {
    setStored((prev) => [...prev.filter((x) => x.measuredOn !== m.measuredOn), m].sort(byDay));
    app.queue({ key: `body:${m.measuredOn}`, method: 'PUT', path: `/api/body/measurements/${m.measuredOn}`, body: m });
  }, [app.queue]);

  const deleteMeasurement = useCallback((day) => {
    setStored((prev) => [...prev.filter((x) => x.measuredOn !== day), { measuredOn: day, deleted: true }].sort(byDay));
    app.queue({ key: `body:${day}`, method: 'DELETE', path: `/api/body/measurements/${day}` });
  }, [app.queue]);

  const saveSettings = useCallback((s) => {
    setSettings(s);
    app.queue({ key: 'body-settings', method: 'PUT', path: '/api/body/settings', body: s });
  }, [app.queue]);

  const due = useMemo(() => reminders(measurements, settings), [measurements, settings]);

  return {
    measurements, settings, strength, due, anyDue: anyDue(due),
    saveMeasurement, deleteMeasurement, saveSettings, refresh,
  };
}
