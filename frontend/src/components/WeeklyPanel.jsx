import { useEffect, useMemo, useState } from 'preact/hooks';
import { apiGet } from '../api.js';
import { formatShortDate } from '../format.js';
import {
  AREA_LABELS, GOALS, actionOf, currentGym, lastActiveWeek, loadText, suggestionText, volumeRows, volumeSummary,
} from '../insights.js';
import { isoDay } from '../body.js';
import { formatKg } from '../session.js';
import { load, save } from '../storage.js';
import { Sheet } from './Sheet.jsx';
import { Stepper } from './Stepper.jsx';

const WEEKS = 12;
const STATUS_TEXT = { nada: 'sin series', bajo: 'por debajo', ok: 'en objetivo', alto: 'por encima' };

/** Barra con la franja del objetivo (min–max) y las series hechas. */
function VolumeBar({ row, scaleMax }) {
  const pct = (n) => `${Math.min(100, (n / scaleMax) * 100)}%`;
  return (
    <div class="vbar" aria-hidden="true">
      <span class="vbar-target" style={{ left: pct(row.min), width: `calc(${pct(row.max)} - ${pct(row.min)})` }} />
      <span class={`vbar-fill ${row.status}`} style={{ width: pct(row.sets) }} />
    </div>
  );
}

function TargetSheet({ row, insights, onClose }) {
  const [min, setMin] = useState(row.min);
  const [max, setMax] = useState(row.max);
  const [error, setError] = useState(null);
  const run = (p) => p.then(onClose).catch((e) => setError(e.message ?? 'No se ha podido guardar (¿sin conexión?)'));
  return (
    <Sheet title={`Objetivo de ${row.name}`} onClose={onClose}>
      <p class="hint">Series efectivas por semana. Una serie cuenta 1 si el músculo es el principal del ejercicio y 0,5 si es secundario.</p>
      <div class="editor-grid">
        <Stepper label="Mínimo" value={min} step={1} decimals={1} onChange={setMin} />
        <Stepper label="Máximo" value={max} step={1} decimals={1} onChange={setMax} />
      </div>
      {error && <p class="error">{error}</p>}
      <button type="button" class="primary big" disabled={min > max} onClick={() => run(insights.setMuscleTarget(row.code, min, max))}>Guardar</button>
      {row.custom && (
        <button type="button" class="link" onClick={() => run(insights.resetMuscleTarget(row.code))}>Volver al del objetivo general</button>
      )}
    </Sheet>
  );
}

function GoalSheet({ insights, onClose }) {
  const current = insights.settings;
  const [goal, setGoal] = useState(current?.goal ?? 'hipertrofia');
  const [areas, setAreas] = useState(current?.carefulAreas ?? []);
  const [error, setError] = useState(null);
  const toggle = (a) => setAreas(areas.includes(a) ? areas.filter((x) => x !== a) : [...areas, a]);
  return (
    <Sheet title="Objetivo" onClose={onClose}>
      <div class="pick-list">
        {GOALS.map((g) => (
          <button type="button" key={g.id} class={goal === g.id ? 'on' : ''} aria-pressed={goal === g.id} onClick={() => setGoal(g.id)}>
            <strong>{g.label}</strong><br /><small>{g.help}</small>
          </button>
        ))}
      </div>
      <h3>Zonas delicadas</h3>
      <p class="hint">Lesiones o molestias. Al volver tras un parón, los ejercicios que cargan esa zona empiezan más suaves y suben más despacio.</p>
      <div class="chips">
        {(current?.availableAreas ?? Object.keys(AREA_LABELS)).map((a) => (
          <button type="button" key={a} class={`chip ${areas.includes(a) ? 'on' : ''}`} aria-pressed={areas.includes(a)} onClick={() => toggle(a)}>
            {AREA_LABELS[a] ?? a}
          </button>
        ))}
      </div>
      {error && <p class="error">{error}</p>}
      <button
        type="button"
        class="primary big"
        onClick={() => insights.setGoal(goal, areas).then(onClose).catch((e) => setError(e.message ?? 'No se ha podido guardar (¿sin conexión?)'))}
      >
        Guardar
      </button>
    </Sheet>
  );
}

/**
 * Gimnasio actual. En poleas, máquinas y multipower los kilos cambian de un
 * gimnasio a otro, así que las sugerencias y récords de esos ejercicios sólo
 * miran las sesiones del gimnasio actual. El historial no se toca.
 */
function GymSheet({ insights, onClose }) {
  const gyms = insights.settings?.gyms ?? [];
  const current = currentGym(insights.settings);
  const [name, setName] = useState(current?.name ?? '');
  const [since, setSince] = useState('');
  const [error, setError] = useState(null);
  const save = () => insights.setGym(name.trim(), since)
    .then(onClose)
    .catch((e) => setError(e.message ?? 'No se ha podido guardar (¿sin conexión?)'));
  return (
    <Sheet title="Gimnasio" onClose={onClose}>
      <p class="hint">
        Las sesiones nuevas se guardan en el gimnasio actual. En poleas, máquinas y multipower los kilos no se
        comparan entre gimnasios: sus sugerencias y récords empiezan de cero en el nuevo. Barra, mancuernas y
        peso corporal siguen igual. No se borra nada del historial.
      </p>
      <label class="field">
        <span>Gimnasio actual</span>
        <input type="text" value={name} maxLength={80} placeholder="Fitness Park Parquesur" onInput={(e) => setName(e.currentTarget.value)} />
      </label>
      <label class="field">
        <span>Entreno aquí desde (opcional)</span>
        <input type="date" value={since} max={isoDay()} onInput={(e) => setSince(e.currentTarget.value)} />
      </label>
      <p class="hint">Con fecha, lo que ya apuntaste desde ese día pasa a este gimnasio.</p>
      {gyms.length > 0 && (
        <ul class="gym-list">
          {gyms.map((g) => (
            <li key={g.id ?? 'none'}>
              <span>{g.name ?? 'Anterior / sin indicar'}{g.current && <small> · actual</small>}</span>
              <small>{g.sessions} {g.sessions === 1 ? 'sesión' : 'sesiones'}</small>
            </li>
          ))}
        </ul>
      )}
      {error && <p class="error">{error}</p>}
      <button type="button" class="primary big" disabled={!name.trim()} onClick={save}>Guardar</button>
    </Sheet>
  );
}

/** Lista de "próxima sesión": qué toca en cada ejercicio, lo más reciente primero. */
export function SuggestionList({ suggestions, limit = 8, onPick }) {
  const [all, setAll] = useState(false);
  // primero lo que cambia (subir, bajar, retomar); dentro, lo más reciente
  const changes = (s) => (s.action === 'MANTENER' ? 1 : 0);
  const sorted = [...suggestions].sort((a, b) => changes(a) - changes(b)
    || (a.basedOnStartedAt < b.basedOnStartedAt ? 1 : -1));
  const shown = all ? sorted : sorted.slice(0, limit);
  if (!sorted.length) return <p class="hint">Cuando apuntes series, aquí verás qué peso toca la próxima vez en cada ejercicio.</p>;
  return (
    <>
      <ul class="pick-list">
        {shown.map((s) => (
          <li key={s.exerciseId}>
            <details class={`suggestion ${actionOf(s).cls}`}>
              <summary>
                <span class="suggestion-tag">{actionOf(s).label}</span>
                <span class="suggestion-name">{s.exerciseName}</span>
                <strong>{suggestionText(s)}</strong>
              </summary>
              <p>{s.reason}</p>
              <p class="hint">
                Última vez: {formatShortDate(s.basedOnDay)} · {loadText(s.previousWeightKg, s.loadType)} · rango {s.repMin}–{s.repMax}
                {onPick && <> · <button type="button" class="link inline" onClick={() => onPick(s)}>ver progreso</button></>}
              </p>
            </details>
          </li>
        ))}
      </ul>
      {sorted.length > limit && (
        <button type="button" class="link" onClick={() => setAll(!all)}>{all ? 'Ver menos' : `Ver los ${sorted.length}`}</button>
      )}
    </>
  );
}

export function WeeklyPanel({ app, insights, onPickExercise }) {
  const [data, setData] = useState(() => load('muscle-volume', null));
  const [error, setError] = useState(null);
  const [week, setWeek] = useState(null);
  const [average, setAverage] = useState(false);
  const [sheet, setSheet] = useState(null);

  const goalKey = `${insights.settings?.goal}|${insights.fetchedAt}`;
  useEffect(() => {
    let cancelled = false;
    apiGet(`/api/metrics/muscle-volume?weeks=${WEEKS}`)
      .then((d) => { if (!cancelled) { setData(d); save('muscle-volume', d); setError(null); } })
      .catch(() => !cancelled && setError('No se han podido actualizar los datos (¿sin conexión?).'));
    return () => { cancelled = true; };
  }, [goalKey, app.sync.pending === 0]);

  const weekIndex = week ?? lastActiveWeek(data);
  const rows = useMemo(() => volumeRows(data, weekIndex, average ? 4 : 1), [data, weekIndex, average]);
  const scaleMax = Math.max(20, ...rows.map((r) => Math.max(r.sets, r.max))) * 1.05;
  const goal = GOALS.find((g) => g.id === (insights.settings?.goal ?? data?.goal)) ?? GOALS[0];
  const areas = insights.settings?.carefulAreas ?? [];
  const gym = currentGym(insights.settings);

  return (
    <div class="weekly">
      <button type="button" class="goal-btn" onClick={() => setSheet({ kind: 'goal' })}>
        <span>Objetivo: <strong>{goal.label}</strong>{areas.length > 0 && <small> · cuidado: {areas.map((a) => AREA_LABELS[a] ?? a).join(', ')}</small>}</span>
        <span aria-hidden="true">⚙</span>
      </button>
      <button type="button" class="goal-btn" onClick={() => setSheet({ kind: 'gym' })}>
        <span>Gimnasio: <strong>{gym?.name ?? 'sin indicar'}</strong></span>
        <span aria-hidden="true">⚙</span>
      </button>

      <h2>Volumen por músculo</h2>
      {error && <p class="warn">{error}</p>}
      {!data && !error && <p class="empty">Cargando…</p>}
      {data && (
        <>
          <div class="week-nav">
            <button type="button" class="icon-btn" disabled={weekIndex === 0} onClick={() => setWeek(weekIndex - 1)} aria-label="Semana anterior">‹</button>
            <span>
              {average ? '4 semanas hasta el ' : 'Semana del '}{formatShortDate(data.weeks[weekIndex])}
            </span>
            <button type="button" class="icon-btn" disabled={weekIndex === data.weeks.length - 1} onClick={() => setWeek(weekIndex + 1)} aria-label="Semana siguiente">›</button>
          </div>
          <div class="segmented" role="group" aria-label="Periodo">
            <button type="button" class={!average ? 'on' : ''} aria-pressed={!average} onClick={() => setAverage(false)}>Esa semana</button>
            <button type="button" class={average ? 'on' : ''} aria-pressed={average} onClick={() => setAverage(true)}>Media de 4</button>
          </div>
          <p class="hint">{volumeSummary(rows)}. La franja es tu objetivo; toca un músculo para cambiarlo.</p>
          <ul class="volume-list">
            {rows.map((r) => (
              <li key={r.code}>
                <button type="button" onClick={() => setSheet({ kind: 'target', row: r })} aria-label={`${r.name}: ${formatKg(r.sets)} series, objetivo ${r.min} a ${r.max}, ${STATUS_TEXT[r.status]}`}>
                  <span class="volume-head">
                    <span>{r.name}{r.custom && <small> ✎</small>}</span>
                    <span class={`volume-num ${r.status}`}>{formatKg(r.sets)} <small>/ {formatKg(r.min)}–{formatKg(r.max)}</small></span>
                  </span>
                  <VolumeBar row={r} scaleMax={scaleMax} />
                </button>
              </li>
            ))}
          </ul>
        </>
      )}

      <h2>Próxima sesión</h2>
      <p class="hint">Doble progresión: con todas las series arriba del rango y 2 o más repeticiones en reserva, toca subir. Se aplica sola al repetir una sesión; toca una para ver el porqué.</p>
      <SuggestionList suggestions={insights.suggestions} onPick={onPickExercise} />

      {sheet?.kind === 'goal' && <GoalSheet insights={insights} onClose={() => setSheet(null)} />}
      {sheet?.kind === 'gym' && <GymSheet insights={insights} onClose={() => setSheet(null)} />}
      {sheet?.kind === 'target' && <TargetSheet row={sheet.row} insights={insights} onClose={() => setSheet(null)} />}
    </div>
  );
}
