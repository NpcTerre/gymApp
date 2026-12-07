import { useMemo, useState } from 'preact/hooks';
import {
  FIELD, FIELDS, changeOver, compositionHint, daysBetween, groupRelativeStrength, indicators, isoDay,
  seriesOf, tapeFields, weeklyAverages, weightTrend,
} from '../body.js';
import { formatShortDate } from '../format.js';
import { formatKg } from '../session.js';
import { LineChart } from './LineChart.jsx';
import { MeasureSheet } from './MeasureSheet.jsx';
import { Sheet } from './Sheet.jsx';

const RANGES = [
  { days: 90, label: '3 m' },
  { days: 180, label: '6 m' },
  { days: 365, label: '1 año' },
  { days: 36500, label: 'Todo' },
];

const dateOf = (day) => new Date(`${day}T12:00:00`);
const fmt = (v, decimals = 1) => v.toLocaleString('es-ES', { minimumFractionDigits: decimals, maximumFractionDigits: decimals });
const signed = (v, decimals = 1) => `${v >= 0 ? '+' : '−'}${fmt(Math.abs(v), decimals)}`;
const ago = (n) => (n === 0 ? 'hoy' : n === 1 ? 'ayer' : `hace ${n} días`);

function Reminder({ due, onWeigh, onMeasure }) {
  const items = [];
  if (due.weigh?.due) {
    items.push(
      <div class="reminder" key="w">
        <span>⚖️ Toca pesarte{due.weigh.since != null ? ` · última vez ${ago(due.weigh.since)}` : ''}</span>
        <button type="button" class="small primary" onClick={onWeigh}>Pesarme</button>
      </div>,
    );
  }
  if (due.measure?.due) {
    items.push(
      <div class="reminder" key="m">
        <span>📏 Toca medirte{due.measure.since != null ? ` · última vez ${ago(due.measure.since)}` : ''}</span>
        <button type="button" class="small primary" onClick={onMeasure}>Medirme</button>
      </div>,
    );
  }
  if (items.length) return <div class="reminders">{items}</div>;
  const next = [
    due.weigh && `próximo pesaje ${due.weigh.inDays === 1 ? 'mañana' : `en ${due.weigh.inDays} días`}`,
    due.measure && `medidas ${due.measure.inDays === 1 ? 'mañana' : `en ${due.measure.inDays} días`}`,
  ].filter(Boolean);
  return next.length ? <p class="hint">✓ Al día: {next.join(' · ')}.</p> : null;
}

function WeightSection({ measurements, days }) {
  const [mode, setMode] = useState('semanal');
  const today = isoDay();
  const weekly = useMemo(() => weeklyAverages(measurements), [measurements]);
  const trend = weightTrend(weekly, 4);
  const waist = changeOver(measurements, 'waistCm', 28, today);
  const hint = compositionHint(trend, waist);
  const inRange = (day) => daysBetween(day, today) <= days;

  const points = mode === 'semanal'
    ? weekly.filter((w) => inRange(w.week)).map((w) => ({
      date: dateOf(w.week), value: w.value, detail: `semana del ${formatShortDate(dateOf(w.week))} · ${w.weighIns} pesaje${w.weighIns > 1 ? 's' : ''}`,
    }))
    : seriesOf(measurements, 'weightKg').filter((p) => inRange(p.day)).map((p) => ({ date: dateOf(p.day), value: p.value }));

  if (!weekly.length) return null;
  const current = weekly[weekly.length - 1];

  return (
    <section>
      <h2>Peso</h2>
      <div class="hero">
        <span class="hero-value">{fmt(current.value)} <small>kg de media la semana del {formatShortDate(dateOf(current.week))}</small></span>
        {trend && (
          <span class="hero-delta">
            {signed(trend.perWeek, 2)} kg/semana ({signed(trend.pctPerWeek, 1)} % del peso) en las últimas {trend.weeks} semanas
          </span>
        )}
      </div>
      {hint && <p class="insight">{hint}</p>}
      <div class="segmented" role="group" aria-label="Vista del peso">
        {[['semanal', 'Media semanal'], ['diario', 'Cada pesaje']].map(([id, label]) => (
          <button type="button" key={id} class={mode === id ? 'on' : ''} aria-pressed={mode === id} onClick={() => setMode(id)}>{label}</button>
        ))}
      </div>
      <LineChart points={points} unit="kg" name="Peso corporal" />
      <p class="hint">El peso de un día puede variar ±1 kg por agua y comida: fíate de la media semanal.</p>
    </section>
  );
}

function MeasuresSection({ measurements, settings, days }) {
  const available = useMemo(
    () => [...new Set([...tapeFields(settings), ...FIELDS.filter((f) => f.kind === 'cinta').map((f) => f.key)])]
      .filter((k) => seriesOf(measurements, k).length > 0),
    [measurements, settings],
  );
  const [chosen, setChosen] = useState(null);
  const key = available.includes(chosen) ? chosen : available[0];
  if (!key) return null;

  const field = FIELD[key];
  const today = isoDay();
  const series = seriesOf(measurements, key).filter((p) => daysBetween(p.day, today) <= days);
  const points = series.map((p) => ({ date: dateOf(p.day), value: p.value }));
  const first = series[0];
  const last = series[series.length - 1];

  return (
    <section>
      <h2>Medidas</h2>
      <div class="chips scroll">
        {available.map((k) => (
          <button type="button" key={k} class={`chip ${k === key ? 'on' : ''}`} onClick={() => setChosen(k)}>{FIELD[k].label}</button>
        ))}
      </div>
      {last && (
        <div class="hero">
          <span class="hero-value">{formatKg(last.value)} <small>{field.unit}</small></span>
          {first !== last && (
            <span class="hero-delta">{signed(last.value - first.value)} {field.unit} desde el {formatShortDate(dateOf(first.day))}</span>
          )}
        </div>
      )}
      <LineChart points={points} unit={field.unit} name={field.label} />
    </section>
  );
}

function Indicators({ measurements }) {
  const list = indicators(measurements);
  const hasHeight = seriesOf(measurements, 'heightCm').length > 0;
  return (
    <section>
      <h2>Indicadores</h2>
      {list.length > 0 && (
        <ul class="indicators">
          {list.map((i) => (
            <li key={i.id} class="card" title={i.help}>
              <span class="indicator-label">{i.label}</span>
              <strong>{fmt(i.value, i.decimals)}</strong>
              <small>{i.note}</small>
            </li>
          ))}
        </ul>
      )}
      {!hasHeight && <p class="hint">Apunta tu altura una vez (actívala en Ajustes) para ver el IMC y la relación cintura/altura.</p>}
    </section>
  );
}

function RelativeStrength({ rows }) {
  const groups = useMemo(() => groupRelativeStrength(rows), [rows]);
  const [chosen, setChosen] = useState(null);
  if (!groups.length) return null;
  const g = groups.find((x) => x.exerciseId === chosen) ?? groups[0];
  return (
    <section>
      <h2>Fuerza relativa</h2>
      <p class="hint">1RM estimado ÷ peso corporal de esa semana. Si estás subiendo de peso, lo ideal es que esto no baje: la fuerza crece al menos al mismo ritmo.</p>
      <ul class="pick-list">
        {groups.map((x) => (
          <li key={x.exerciseId}>
            <button type="button" class={x === g ? 'on' : ''} onClick={() => setChosen(x.exerciseId)} aria-pressed={x === g}>
              <span class="strength-row">
                <span>{x.name}</span>
                <span>
                  <strong>{fmt(x.last.ratio, 2)}×</strong>
                  {x.delta != null && <small class={x.delta >= 0 ? 'up' : 'down'}> {signed(x.delta, 2)}</small>}
                </span>
              </span>
            </button>
          </li>
        ))}
      </ul>
      <LineChart
        points={g.points.map((p) => ({
          date: dateOf(p.week), value: p.ratio,
          detail: `${formatKg(p.e1rmKg)} kg ÷ ${formatKg(p.bodyWeightKg)} kg`,
        }))}
        unit="×"
        name={`Fuerza relativa en ${g.name}`}
      />
    </section>
  );
}

function SettingsSheet({ body, onClose }) {
  const [fields, setFields] = useState(body.settings.fields);
  const [weigh, setWeigh] = useState(body.settings.weighEveryDays);
  const [measure, setMeasure] = useState(body.settings.measureEveryDays);
  const toggle = (k) => setFields((f) => (f.includes(k) ? f.filter((x) => x !== k) : [...f, k]));
  const save = () => {
    // en el orden del catálogo, que es el que tiene sentido al medirse
    body.saveSettings({ fields: FIELDS.map((f) => f.key).filter((k) => fields.includes(k)), weighEveryDays: weigh, measureEveryDays: measure });
    onClose();
  };
  const freq = (label, value, set, options) => (
    <div>
      <span class="stepper-label">{label}</span>
      <div class="chips">
        {options.map(([d, l]) => (
          <button type="button" key={d} class={`chip ${value === d ? 'on' : ''}`} aria-pressed={value === d} onClick={() => set(d)}>{l}</button>
        ))}
      </div>
    </div>
  );
  return (
    <Sheet title="Ajustes de medidas" onClose={onClose}>
      <span class="stepper-label">Qué apuntas</span>
      <div class="chips">
        {FIELDS.map((f) => (
          <button type="button" key={f.key} class={`chip ${fields.includes(f.key) ? 'on' : ''}`} aria-pressed={fields.includes(f.key)} onClick={() => toggle(f.key)}>
            {f.label}
          </button>
        ))}
      </div>
      {freq('Recordarme pesarme cada', weigh, setWeigh, [[1, 'día'], [3, '3 días'], [7, 'semana'], [14, '2 semanas']])}
      {freq('Recordarme medirme cada', measure, setMeasure, [[7, 'semana'], [14, '2 semanas'], [28, '4 semanas'], [56, '8 semanas']])}
      <p class="hint">El recordatorio es un aviso en esta pestaña, sin notificaciones.</p>
      <button type="button" class="primary big" disabled={!fields.length} onClick={save}>Guardar</button>
    </Sheet>
  );
}

function HistoryTable({ measurements, settings, onEdit }) {
  const cols = settings.fields.filter((k) => measurements.some((m) => m[k] != null));
  if (!measurements.length) return null;
  return (
    <details class="table-view">
      <summary>Ver todas las medidas</summary>
      <div class="table-scroll">
        <table>
          <thead><tr><th>Día</th>{cols.map((k) => <th key={k}>{FIELD[k].label}</th>)}</tr></thead>
          <tbody>
            {[...measurements].reverse().map((m) => (
              <tr key={m.measuredOn} onClick={() => onEdit(m.measuredOn)} class="clickable">
                <td>{formatShortDate(dateOf(m.measuredOn))}</td>
                {cols.map((k) => <td key={k}>{m[k] == null ? '' : formatKg(m[k])}</td>)}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p class="hint">Toca un día para corregirlo o borrarlo.</p>
    </details>
  );
}

export function Body({ body, app }) {
  const [sheet, setSheet] = useState(null); // {mode, day?} | 'ajustes'
  const [days, setDays] = useState(180);
  const { measurements, settings } = body;

  return (
    <div class="body">
      <Reminder
        due={body.due}
        onWeigh={() => setSheet({ mode: 'peso' })}
        onMeasure={() => setSheet({ mode: 'todo' })}
      />
      <div class="row">
        <button type="button" onClick={() => setSheet({ mode: 'peso' })}>⚖️ Peso</button>
        <button type="button" onClick={() => setSheet({ mode: 'todo' })}>📏 Medidas</button>
        <button type="button" class="icon-btn settings-btn" onClick={() => setSheet('ajustes')} aria-label="Ajustes de medidas">⚙️</button>
      </div>

      {measurements.length === 0 ? (
        <p class="empty">
          {app.loading ? 'Cargando tus medidas…' : 'Apunta tu peso y tus medidas cada cierto tiempo y aquí verás cómo evolucionan junto a tu fuerza.'}
        </p>
      ) : (
        <>
          <div class="segmented" role="group" aria-label="Periodo">
            {RANGES.map((r) => (
              <button type="button" key={r.days} class={days === r.days ? 'on' : ''} aria-pressed={days === r.days} onClick={() => setDays(r.days)}>{r.label}</button>
            ))}
          </div>
          <WeightSection measurements={measurements} days={days} />
          <MeasuresSection measurements={measurements} settings={settings} days={days} />
          <Indicators measurements={measurements} />
          <RelativeStrength rows={body.strength} />
          <HistoryTable measurements={measurements} settings={settings} onEdit={(day) => setSheet({ mode: 'todo', day })} />
        </>
      )}

      {sheet === 'ajustes' && <SettingsSheet body={body} onClose={() => setSheet(null)} />}
      {sheet && sheet !== 'ajustes' && (
        <MeasureSheet body={body} mode={sheet.mode} initialDay={sheet.day} onClose={() => setSheet(null)} />
      )}
    </div>
  );
}
