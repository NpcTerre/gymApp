import { useEffect, useMemo, useState } from 'preact/hooks';
import { apiGet } from '../api.js';
import { formatShortDate } from '../format.js';
import { actionOf, isAssisted, suggestionFor, suggestionText } from '../insights.js';
import { formatKg, recentExercises } from '../session.js';
import { ExercisePicker } from './ExercisePicker.jsx';
import { LineChart } from './LineChart.jsx';
import { Sheet } from './Sheet.jsx';
import { Stepper } from './Stepper.jsx';
import { WeeklyPanel } from './WeeklyPanel.jsx';

const VIEWS = [
  { id: 'semana', label: 'Semana' },
  { id: 'ejercicio', label: 'Por ejercicio' },
];

const METRICS = [
  { id: 'bestE1rmKg', label: '1RM estimado', unit: 'kg', help: 'Epley: peso × (1 + reps/30), mejor serie de cada sesión' },
  { id: 'topWeightKg', label: 'Peso máximo', unit: 'kg', help: 'Serie más pesada de cada sesión' },
  { id: 'volumeKg', label: 'Volumen', unit: 'kg', help: 'Σ peso × reps de las series efectivas' },
];
// En los asistidos los kilos son ayuda: la gráfica principal es la de asistencia y bajar es progresar.
const ASSISTED_METRICS = [
  { id: 'topWeightKg', label: 'Asistencia', unit: 'kg', lowerIsBetter: true, help: 'Serie con menos asistencia de cada sesión: cuanto más baja, mejor' },
  { id: 'bestE1rmKg', label: '1RM estimado', unit: 'kg', help: 'Epley sobre tu peso corporal menos la asistencia (necesita tu peso apuntado en Cuerpo)' },
  { id: 'volumeKg', label: 'Volumen', unit: 'kg', help: 'Σ (peso corporal − asistencia) × reps de las series efectivas' },
];
const RANGES = [
  { days: 90, label: '3 m' },
  { days: 180, label: '6 m' },
  { days: 365, label: '1 año' },
  { days: 3650, label: 'Todo' },
];

/** Si un día hay dos sesiones con el ejercicio, se queda la mejor (un punto por día). */
function bestPerDay(rows, { id: key, lowerIsBetter }) {
  const byDay = new Map();
  for (const r of rows) {
    if (r[key] == null) continue;
    const prev = byDay.get(r.localDay);
    if (!prev || (lowerIsBetter ? Number(r[key]) < Number(prev[key]) : Number(r[key]) > Number(prev[key]))) byDay.set(r.localDay, r);
  }
  return [...byDay.values()];
}

/** Pestaña Progreso: panel semanal (volumen y próxima sesión) o detalle de un ejercicio. */
export function Progress({ app, insights }) {
  const [view, setView] = useState('semana');
  const [exercise, setExercise] = useState(null);
  return (
    <>
      <div class="segmented" role="group" aria-label="Vista">
        {VIEWS.map((v) => (
          <button type="button" key={v.id} class={view === v.id ? 'on' : ''} aria-pressed={view === v.id} onClick={() => setView(v.id)}>{v.label}</button>
        ))}
      </div>
      {view === 'semana'
        ? (
          <WeeklyPanel
            app={app}
            insights={insights}
            onPickExercise={(s) => { setExercise({ exerciseId: s.exerciseId, name: s.exerciseName }); setView('ejercicio'); }}
          />
        )
        : <ExerciseProgress app={app} insights={insights} exercise={exercise} setExercise={setExercise} />}
    </>
  );
}

/** Mejor 1RM estimado, serie más pesada, mejor sesión y récords por repeticiones. */
function Records({ record, exerciseId, sync }) {
  const [reps, setReps] = useState(null);
  useEffect(() => {
    let cancelled = false;
    setReps(null);
    apiGet(`/api/metrics/records/${exerciseId}/reps`).then((d) => !cancelled && setReps(d)).catch(() => {});
    return () => { cancelled = true; };
  }, [exerciseId, sync]);
  if (!record) return null;
  const assisted = isAssisted(record.loadType);
  return (
    <section>
      <h3>Récords</h3>
      <ul class="records">
        {record.bestE1rmKg != null && (
          <li>
            <small>1RM estimado</small>
            <strong>{formatKg(record.bestE1rmKg)} kg</strong>
            <small>{formatKg(record.bestE1rmWeightKg)}×{record.bestE1rmReps} · {formatShortDate(record.bestE1rmDay)}</small>
          </li>
        )}
        <li>
          <small>{assisted ? 'Menos asistencia' : 'Más peso'}</small>
          <strong>{formatKg(record.maxWeightKg)} kg</strong>
          <small>×{record.maxWeightReps} · {formatShortDate(record.maxWeightDay)}</small>
        </li>
        {record.bestVolumeKg != null && (
          <li>
            <small>Mejor sesión</small>
            <strong>{formatKg(Math.round(Number(record.bestVolumeKg)))} kg</strong>
            <small>volumen · {formatShortDate(record.bestVolumeDay)}</small>
          </li>
        )}
      </ul>
      {reps?.length > 0 && (
        <details class="table-view">
          <summary>Récords por repeticiones</summary>
          <table>
            <thead><tr><th>Al menos</th><th>{assisted ? 'Asistencia' : 'Peso'}</th><th>Hecho</th><th>Día</th></tr></thead>
            <tbody>
              {reps.map((r) => (
                <tr key={r.reps}>
                  <td>{r.reps} {r.reps === 1 ? 'rep' : 'reps'}</td>
                  <td>{formatKg(r.weightKg)} kg</td>
                  <td>{formatKg(r.weightKg)}×{r.doneReps}</td>
                  <td>{formatShortDate(r.localDay)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </details>
      )}
    </section>
  );
}

function RangeSheet({ suggestion, insights, onClose }) {
  const [min, setMin] = useState(suggestion.repMin);
  const [max, setMax] = useState(suggestion.repMax);
  const [inc, setInc] = useState(Number(suggestion.incrementKg));
  const [error, setError] = useState(null);
  const run = (p) => p.then(onClose).catch((e) => setError(e.message ?? 'No se ha podido guardar (¿sin conexión?)'));
  return (
    <Sheet title={`Rango de ${suggestion.exerciseName}`} onClose={onClose}>
      <p class="hint">Doble progresión: trabajas con el mismo peso hasta llegar al máximo de repeticiones en todas las series; entonces {isAssisted(suggestion.loadType) ? 'quitas esa asistencia' : 'subes el incremento'} y vuelves al mínimo.</p>
      <div class="editor-grid">
        <Stepper label="Reps mín." value={min} step={1} min={1} decimals={0} onChange={setMin} />
        <Stepper label="Reps máx." value={max} step={1} min={1} decimals={0} onChange={setMax} />
      </div>
      <Stepper label="Incremento" suffix="kg" value={inc} step={0.5} min={0.5} onChange={setInc} />
      {error && <p class="error">{error}</p>}
      <button type="button" class="primary big" disabled={min > max || max > 30} onClick={() => run(insights.setRepRange(suggestion.exerciseId, min, max, inc))}>Guardar</button>
      {suggestion.customRange && (
        <button type="button" class="link" onClick={() => run(insights.resetRepRange(suggestion.exerciseId))}>Volver al rango por defecto</button>
      )}
    </Sheet>
  );
}

function ExerciseProgress({ app, insights, exercise, setExercise }) {
  const recent = useMemo(() => recentExercises(app.history).slice(0, 8), [app.history]);
  const [rangeSheet, setRangeSheet] = useState(false);
  const [metricId, setMetricId] = useState(null);
  const [days, setDays] = useState(180);
  const [data, setData] = useState(null);
  const [error, setError] = useState(null);
  const [picking, setPicking] = useState(false);

  const selected = exercise ?? recent[0] ?? null;
  const loadType = selected ? app.catalog.find((e) => e.exerciseId === selected.exerciseId)?.loadType : null;
  const assisted = isAssisted(loadType);
  const metrics = assisted ? ASSISTED_METRICS : METRICS;
  const metric = metrics.find((m) => m.id === metricId) ?? metrics[0];
  const suggestion = selected ? suggestionFor(insights?.suggestions, selected.exerciseId, app.history) : null;
  const record = selected ? insights?.records?.find((r) => r.exerciseId === selected.exerciseId) : null;

  useEffect(() => {
    if (!selected) return undefined;
    let cancelled = false;
    setError(null);
    apiGet(`/api/metrics/progression/${selected.exerciseId}?days=${days}`)
      .then((d) => !cancelled && setData(d))
      .catch(() => !cancelled && setError('No se han podido cargar los datos (¿sin conexión?).'));
    return () => { cancelled = true; };
  }, [selected?.exerciseId, days, app.sync.pending === 0]);

  const points = bestPerDay(data ?? [], metric)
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

      {suggestion && (
        <div class={`suggestion open ${actionOf(suggestion).cls}`}>
          <div class="suggestion-head">
            <span class="suggestion-tag">{actionOf(suggestion).label}</span>
            <strong>Próxima vez: {suggestionText(suggestion)}</strong>
          </div>
          <p>{suggestion.reason}</p>
          <button type="button" class="link inline" onClick={() => setRangeSheet(true)}>
            Rango {suggestion.repMin}–{suggestion.repMax} reps, {assisted ? '−' : '+'}{formatKg(suggestion.incrementKg)} kg{suggestion.customRange ? ' (tuyo)' : ''} · cambiar
          </button>
        </div>
      )}

      <div class="segmented" role="group" aria-label="Métrica">
        {metrics.map((m) => (
          <button type="button" key={m.id} class={metric.id === m.id ? 'on' : ''} aria-pressed={metric.id === m.id} onClick={() => setMetricId(m.id)}>{m.label}</button>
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
            <thead><tr><th>Día</th><th>1RM est.</th><th>{assisted ? 'Asist.' : 'Máx.'}</th><th>Series</th><th>Volumen</th></tr></thead>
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

      <Records record={record} exerciseId={selected.exerciseId} sync={app.sync.pending === 0} />

      {rangeSheet && suggestion && <RangeSheet suggestion={suggestion} insights={insights} onClose={() => setRangeSheet(false)} />}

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
