// Estado de métricas y sugerencias: se piden al servidor y se guardan en el
// móvil, para que la sugerencia aparezca al repetir una sesión aunque en el
// gimnasio no haya cobertura. Se vuelven a pedir cada vez que la cola de
// envíos se vacía (es decir, cuando el servidor ya tiene la última sesión).
import { useCallback, useEffect, useState } from 'preact/hooks';
import { apiDelete, apiGet, apiPut } from './api.js';
import { load, save } from './storage.js';

const EMPTY = { suggestions: [], records: [], fetchedAt: null };

export function useInsights(app) {
  const [data, setData] = useState(() => load('insights', EMPTY));
  const [settings, setSettings] = useState(() => load('training-settings', null));
  useEffect(() => save('insights', data), [data]);
  useEffect(() => save('training-settings', settings), [settings]);

  const refresh = useCallback(async () => {
    try {
      const [suggestions, records, s] = await Promise.all([
        apiGet('/api/training/load-suggestions'),
        apiGet('/api/metrics/records'),
        apiGet('/api/training/settings'),
      ]);
      setData({ suggestions, records, fetchedAt: new Date().toISOString() });
      setSettings(s);
    } catch {
      // sin conexión o servidor dormido: seguimos con lo guardado
    }
  }, []);

  const synced = app.sync.pending === 0;
  useEffect(() => {
    if (synced && app.online) refresh();
  }, [synced, app.online, refresh]);

  // Cambios de configuración: necesitan conexión (no son urgentes en el gimnasio).
  const change = useCallback(async (fn) => {
    await fn();
    await refresh();
  }, [refresh]);

  return {
    ...data,
    settings,
    refresh,
    setGoal: (goal, carefulAreas) => change(() => apiPut('/api/training/settings', { goal, carefulAreas })),
    setMuscleTarget: (code, minSets, maxSets) => change(() => apiPut(`/api/training/muscles/${code}/target`, { minSets, maxSets })),
    resetMuscleTarget: (code) => change(() => apiDelete(`/api/training/muscles/${code}/target`)),
    setRepRange: (exerciseId, repMin, repMax, incrementKg) => change(() => apiPut(`/api/training/exercises/${exerciseId}/rep-range`, { repMin, repMax, incrementKg })),
    resetRepRange: (exerciseId) => change(() => apiDelete(`/api/training/exercises/${exerciseId}/rep-range`)),
    setGym: (name, since) => change(() => apiPut('/api/training/gym', { name, since: since || null })),
  };
}
