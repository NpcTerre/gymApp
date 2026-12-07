import { useEffect, useMemo, useState } from 'preact/hooks';
import { apiGet } from '../api.js';
import { formatShortDate } from '../format.js';
import { formatKg, recentExercises } from '../session.js';
import { ExercisePicker } from './ExercisePicker.jsx';
import { LineChart } from './LineChart.jsx';

const METRICS = [
  { id: 'bestE1rmKg', label: '1RM estimado', unit: 'kg', help: 'Epley: peso × (1 + reps/30), mejor serie de cada sesión' },
  { id: 'topWeightKg', label: 'Peso máximo', unit: 'kg', help: 'Serie más pesada de cada sesión' },
  { id: 'volumeKg', label: 'Volumen', unit: 'kg', help: 'Σ peso × reps de las series efectivas' },
];
const RANGES = [
  { days: 90, label: '3 m' },
  { days: 180, label: '6 m' },
  { days: 365, label: '1 año' },
  { days: 3650, label: 'Todo' },
];

/** Si un día hay dos sesiones con el ejercicio, se queda la mejor (un punto por día). */
function bestPerDay(rows, key) {
  const byDay = new Map();
  for (const r of rows) {
    if (r[key] == null) continue;
    const prev = byDay.get(r.localDay);
    if (!prev || Number(r[key]) > Number(prev[key])) byDay.set(r.localDay, r);
  }
  return [...byDay.values()];
}

export function Progress({ app }) {
  const recent = useMemo(() => recentExercises(app.history).slice(0, 8), [app.history]);
  const [exercise, setExercise] = useState(null);
  const [metric, setMetric] = useState(METRICS[0]);
  const [days, setDays] = useState(180);
  const [data, setData] = useState(null);
  const [error, setError] = useState(null);
  const [picking, setPicking] = useState(false);

  const selected = exercise ?? recent[0] ?? null;

  useEffect(() => {
    if (!selected) return undefined;
    let cancelled = false;
    setError(null);
    apiGet(`/api/metrics/progression/${selected.exerciseId}?days=${days}`)
      .then((d) => !cancelled && setData(d))
      .catch(() => !cancelled && setError('No se han podido cargar los datos (¿sin conexión?).'));
    return () => { cancelled = true; };
  }, [selected?.exerciseId, days, app.sync.pending === 0]);

  const points = bestPerDay(data ?? [], metric.id)
    .map((p) => ({
      date: new Date(`${p.localDay}T12:00:00`),
      value: Number(p[metric.id]),
      detail: `${p.effectiveSets} series`,
      raw: p,
    }));
  const first = points[0];
  const last = points[points.length - 1];
  const delta = first && last ? last.value - first.value : 0;

  if (!selected) {
    if (app.loading) return <p class="empty">Cargando tus sesiones…</p>;
    return <p class="empty">Cuando apuntes tu primera sesión, aquí verás cómo progresa cada ejercicio.</p>;
  }

  return (
    <div class="progress">
      <div class="chips scroll">
        {recent.map((e) => (
          <button type="button" key={e.exerciseId} class={`chip ${e.exerciseId === selected.exerciseId ? 'on' : ''}`} onClick={() => setExercise(e)}>
            {e.name}
          </button>
        ))}
        <button type="button" class="chip" onClick={() => setPicking(true)}>Buscar…</button>
      </div>

      <h2>{selected.name}</h2>

      <div class="segmented" role="group" aria-label="Métrica">
        {METRICS.map((m) => (
          <button type="button" key={m.id} class={metric.id === m.id ? 'on' : ''} aria-pressed={metric.id === m.id} onClick={() => setMetric(m)}>{m.label}</button>
        ))}
      </div>

      {last && (
        <div class="hero">
          <span class="hero-value">{formatKg(last.value)} <small>{metric.unit}</small></span>
          <span class="hero-delta">
            {delta >= 0 ? '+' : '−'}{formatKg(Math.abs(delta))} {metric.unit} desde el {formatShortDate(first.date)}
          </span>
        </div>
      )}

      {error && <p class="warn">{error}</p>}
      <LineChart points={points} unit={metric.unit} name={`${metric.label} de ${selected.name}`} />
      <p class="hint">{metric.help}</p>

      <div class="segmented" role="group" aria-label="Periodo">
        {RANGES.map((r) => (
          <button type="button" key={r.days} class={days === r.days ? 'on' : ''} aria-pressed={days === r.days} onClick={() => setDays(r.days)}>{r.label}</button>
        ))}
      </div>

      {points.length > 0 && (
        <details class="table-view">
          <summary>Ver como tabla</summary>
          <table>
            <thead><tr><th>Día</th><th>1RM est.</th><th>Máx.</th><th>Series</th><th>Volumen</th></tr></thead>
            <tbody>
              {[...points].reverse().map(({ raw }) => (
                <tr key={raw.sessionId}>
                  <td>{formatShortDate(raw.localDay)}</td>
                  <td>{formatKg(raw.bestE1rmKg)}</td>
                  <td>{formatKg(raw.topWeightKg)}</td>
                  <td>{raw.effectiveSets}</td>
                  <td>{formatKg(raw.volumeKg)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </details>
      )}

      {picking && (
        <ExercisePicker
          app={app}
          title="Ver progreso de…"
          onClose={() => setPicking(false)}
          onPick={(e) => { setExercise({ exerciseId: e.exerciseId, name: e.name }); setPicking(false); }}
        />
      )}
    </div>
  );
}
