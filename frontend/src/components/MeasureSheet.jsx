import { useMemo, useState } from 'preact/hooks';
import { FIELD, buildMeasurement, isEmptyMeasurement, isoDay, latest } from '../body.js';
import { formatShortDate } from '../format.js';
import { formatKg } from '../session.js';
import { Sheet } from './Sheet.jsx';

const parse = (s) => {
  if (s == null || String(s).trim() === '') return null;
  const n = Number(String(s).replace(',', '.'));
  return Number.isFinite(n) ? n : NaN;
};
const show = (v) => (v == null ? '' : String(v).replace('.', ','));

/**
 * Un campo de medida: vacío muestra la última como sugerencia; − / + parten
 * de la última, así que si has subido medio centímetro es un solo toque.
 */
function MeasureInput({ field, value, last, onChange }) {
  const n = parse(value);
  const invalid = Number.isNaN(n) || (n != null && (n < field.min || n > field.max));
  const base = n != null && !Number.isNaN(n) ? n : last?.value ?? null;
  const bump = (d) => base != null && onChange(show(Math.round((base + d) * 10) / 10));
  const delta = n != null && !invalid && last ? n - last.value : null;
  return (
    <div class={`measure ${invalid ? 'invalid' : ''}`}>
      <label class="stepper-label" for={`m-${field.key}`}>
        {field.label}
        {delta != null && Math.abs(delta) >= 0.05 && (
          <span class="measure-delta"> {delta > 0 ? '+' : '−'}{formatKg(Math.abs(delta))}</span>
        )}
      </label>
      <div class="stepper-row">
        <button type="button" class="step-btn" disabled={base == null} onClick={() => bump(-field.step)} aria-label={`${field.label} menos ${field.step}`}>−</button>
        <input
          id={`m-${field.key}`}
          type="text"
          inputMode="decimal"
          autoComplete="off"
          value={value}
          placeholder={last ? show(last.value) : '—'}
          aria-invalid={invalid}
          onInput={(e) => onChange(e.currentTarget.value)}
        />
        <span class="stepper-suffix">{field.unit}</span>
        <button type="button" class="step-btn" disabled={base == null} onClick={() => bump(field.step)} aria-label={`${field.label} más ${field.step}`}>+</button>
      </div>
      {invalid && <span class="error">Entre {field.min} y {field.max} {field.unit}</span>}
    </div>
  );
}

/**
 * Apuntar las medidas de un día. mode "peso" sólo pide el peso (lo de cada
 * semana, dos toques); "todo" pide todas las medidas que sigues.
 */
export function MeasureSheet({ body, mode, initialDay, onClose }) {
  const [day, setDay] = useState(initialDay ?? isoDay());
  const existing = body.measurements.find((m) => m.measuredOn === day) ?? null;
  const keys = mode === 'peso'
    ? ['weightKg']
    : [...new Set([...body.settings.fields, ...Object.keys(FIELD).filter((k) => existing?.[k] != null)])];

  const initialValues = (m) => Object.fromEntries(keys.map((k) => [k, show(m?.[k])]));
  const [values, setValues] = useState(() => initialValues(existing));
  const [notes, setNotes] = useState(existing?.notes ?? '');
  const [loadedDay, setLoadedDay] = useState(day);
  if (loadedDay !== day) {
    // al cambiar de día se cargan las medidas de ese día
    setLoadedDay(day);
    setValues(initialValues(existing));
    setNotes(existing?.notes ?? '');
  }

  // "último valor" = el más reciente anterior a ese día (para sugerir y comparar)
  const before = useMemo(() => body.measurements.filter((m) => m.measuredOn < day), [body.measurements, day]);
  const parsed = Object.fromEntries(keys.map((k) => [k, parse(values[k])]));
  const invalid = keys.some((k) => {
    const n = parsed[k];
    return Number.isNaN(n) || (n != null && (n < FIELD[k].min || n > FIELD[k].max));
  });
  const result = buildMeasurement(day, existing, parsed, mode === 'peso' ? undefined : notes);
  const empty = isEmptyMeasurement(result);
  const future = day > isoDay();

  const submit = (e) => {
    e.preventDefault();
    if (invalid || future) return;
    if (empty) {
      if (existing) body.deleteMeasurement(day);
    } else {
      body.saveMeasurement(result);
    }
    onClose();
  };

  return (
    <Sheet title={mode === 'peso' ? 'Peso de hoy' : 'Medidas'} onClose={onClose}>
      <form onSubmit={submit} class="measure-form">
        <label class="stepper-label measure-day">
          Día
          <input type="date" value={day} max={isoDay()} onInput={(e) => e.currentTarget.value && setDay(e.currentTarget.value)} />
        </label>
        {existing && <p class="hint">Ya tienes medidas del {formatShortDate(`${day}T12:00:00`)}: las estás corrigiendo.</p>}
        <div class={mode === 'peso' ? '' : 'measure-grid'}>
          {keys.map((k) => (
            <MeasureInput
              key={k}
              field={FIELD[k]}
              value={values[k]}
              last={latest(before, k)}
              onChange={(v) => setValues((s) => ({ ...s, [k]: v }))}
            />
          ))}
        </div>
        {mode !== 'peso' && (
          <>
            <details class="measure-help">
              <summary>Cómo medir para que sea comparable</summary>
              <ul>
                <li>Mismo momento: por la mañana, en ayunas y después de ir al baño.</li>
                {keys.filter((k) => FIELD[k].help).map((k) => <li key={k}><strong>{FIELD[k].label}:</strong> {FIELD[k].help}</li>)}
              </ul>
            </details>
            <textarea rows={2} placeholder="Notas (opcional)" value={notes} onInput={(e) => setNotes(e.currentTarget.value)} />
          </>
        )}
        {future && <p class="error">No se pueden apuntar medidas de días futuros.</p>}
        <button type="submit" class="primary big" disabled={invalid || future || (empty && !existing)}>
          {empty && existing ? 'Borrar las medidas de ese día' : 'Guardar'}
        </button>
        {existing && !empty && (
          <button type="button" class="link danger-link" onClick={() => { body.deleteMeasurement(day); onClose(); }}>
            Borrar este día
          </button>
        )}
      </form>
    </Sheet>
  );
}
