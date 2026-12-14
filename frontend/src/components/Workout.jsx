import { useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { daysAgo, formatDuration } from '../format.js';
import { ACTIONS, applySuggestion, newRecords, suggestionFor, suggestionText } from '../insights.js';
import {
  addExercise, doneCount, effectiveCount, formatKg, labelsFromHistory, lastPerformance, lastPerformedAt, logSet,
  newSession, nextSetNumber, removeExercise, removeSet, repeatFrom, setNumbers, suggestNext, summarizeSets,
  updateSet,
} from '../session.js';
import { ExercisePicker } from './ExercisePicker.jsx';
import { QuickEntry } from './QuickEntry.jsx';
import { Sheet } from './Sheet.jsx';
import { Stepper } from './Stepper.jsx';

const RIR_OPTIONS = [0, 1, 2, 3, 4];

function useNow(intervalMs = 1000) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), intervalMs);
    return () => clearInterval(t);
  }, [intervalMs]);
  return now;
}

/**
 * Guarda en cada ejercicio del borrador la sugerencia y el récord de antes de
 * empezar. Durante la sesión el servidor ya recibe las series de hoy, y si se
 * leyeran de nuevo la sugerencia y el récord ya las incluirían.
 */
function annotate(draft, insights, history) {
  return {
    ...draft,
    exercises: draft.exercises.map((e) => (e.suggestion !== undefined ? e : {
      ...e,
      suggestion: suggestionFor(insights?.suggestions, e.exerciseId, history),
      record: insights?.records?.find((r) => r.exerciseId === e.exerciseId) ?? null,
    })),
  };
}

/** Pantalla sin sesión en curso: repetir una anterior (lo habitual) o empezar de cero. */
function StartScreen({ app, insights }) {
  const [label, setLabel] = useState('');
  const templates = useMemo(() => labelsFromHistory(app.history).slice(0, 6), [app.history]);
  const last = app.history[0];
  // el plan sale de la última vez, con la sugerencia de carga ya aplicada
  const adjust = (exerciseId, sets) => applySuggestion(sets, suggestionFor(insights?.suggestions, exerciseId, app.history));
  const start = (session) => app.setDraft(annotate(repeatFrom(session, new Date(), adjust), insights, app.history));
  const comeback = last && (Date.now() - Date.parse(last.startedAt)) / 86_400_000 > 28;

  return (
    <div class="start">
      {templates.length > 0 && (
        <section>
          <h2>Repetir sesión</h2>
          <p class="hint">Mismos ejercicios que la última vez, con la carga ajustada según cómo te fue. Sólo corriges lo que cambie.</p>
          {comeback && (
            <p class="insight">Vuelves tras un parón: el plan baja los pesos de la última vez para recalibrar. Las primeras sesiones, deja unas 3 repeticiones en reserva y apunta el RIR: así la app sabe cuándo subir.</p>
          )}
          <ul class="template-list">
            {templates.map((s) => (
              <li key={s.id}>
                <button type="button" class="template" onClick={() => start(s)}>
                  <strong>{s.label}</strong>
                  <small>{daysAgo(s.startedAt)} · {s.exercises.length} ejercicios</small>
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}
      {last && !last.label && (
        <button type="button" class="template" onClick={() => start(last)}>
          <strong>Repetir la última</strong>
          <small>{daysAgo(last.startedAt)} · {last.exercises.length} ejercicios</small>
        </button>
      )}
      <section>
        <h2>Sesión nueva</h2>
        <form
          class="row"
          onSubmit={(e) => {
            e.preventDefault();
            app.setDraft(newSession(label));
          }}
        >
          <input type="text" placeholder="Etiqueta (Empuje, Pierna…)" value={label} onInput={(e) => setLabel(e.currentTarget.value)} />
          <button type="submit" class="primary">Empezar</button>
        </form>
      </section>
    </div>
  );
}

/** Editor de la serie: viene relleno con lo previsto; un toque en "Apuntar" y listo. */
function SetEditor({ exercise, editing, onLog, onSave, onDelete, onCancel }) {
  const initial = editing != null ? exercise.sets[editing] : suggestNext(exercise);
  const [v, setV] = useState(initial);
  const doneSets = exercise.sets.filter((s) => s.done).length;

  // al apuntar una serie, el editor se rellena con la siguiente
  useEffect(() => {
    setV(editing != null ? exercise.sets[editing] : suggestNext(exercise));
  }, [exercise.id, doneSets, editing]);

  const warmup = v.setType === 'calentamiento';
  // el calentamiento no lleva número: la "Serie 1" es la primera efectiva
  const setLabel = warmup ? 'Calentamiento'
    : `Serie ${editing != null ? setNumbers(exercise.sets.map((s, i) => (i === editing ? v : s)))[editing] : nextSetNumber(exercise.sets)}`;

  return (
    <div class="editor">
      <div class="editor-grid">
        <Stepper label="Peso" suffix="kg" value={v.weightKg} step={2.5} onChange={(weightKg) => setV({ ...v, weightKg })} />
        <Stepper label="Reps" value={v.reps} step={1} min={1} decimals={0} onChange={(reps) => setV({ ...v, reps })} />
      </div>
      <div class="chips" role="group" aria-label="Repeticiones en reserva">
        <span class="chips-label">RIR</span>
        {RIR_OPTIONS.map((r) => (
          <button
            type="button"
            key={r}
            class={`chip ${v.rir === r ? 'on' : ''}`}
            aria-pressed={v.rir === r}
            onClick={() => setV({ ...v, rir: v.rir === r ? null : r })}
          >
            {r === 4 ? '4+' : r}
          </button>
        ))}
        <button
          type="button"
          class={`chip ${warmup ? 'on' : ''}`}
          aria-pressed={warmup}
          onClick={() => setV({ ...v, setType: warmup ? 'efectiva' : 'calentamiento' })}
        >
          Calentamiento
        </button>
      </div>
      {editing == null ? (
        <button type="button" class="primary big" onClick={() => onLog(v)}>
          ✓ {setLabel} · {formatKg(v.weightKg)} kg × {v.reps}
        </button>
      ) : (
        <div class="row">
          <button type="button" class="danger" onClick={onDelete}>Borrar</button>
          <button type="button" onClick={onCancel}>Cancelar</button>
          <button type="button" class="primary" onClick={() => onSave(v)}>Guardar {setLabel.toLowerCase()}</button>
        </div>
      )}
    </div>
  );
}

/** "↑ 62,5 kg × 6" y, al tocar, el porqué. */
function SuggestionHint({ suggestion }) {
  if (!suggestion) return null;
  const a = ACTIONS[suggestion.action];
  return (
    <details class={`suggestion ${a.cls}`}>
      <summary>
        <span class="suggestion-tag">{a.label}</span>
        <strong>{suggestionText(suggestion)}</strong>
        <small>rango {suggestion.repMin}–{suggestion.repMax}</small>
      </summary>
      <p>{suggestion.reason}</p>
    </details>
  );
}

function ExerciseCard({ app, exercise, index, open, onOpen, onCompleted, previous, suggestion, record }) {
  const [editing, setEditing] = useState(null);
  const [confirmRemove, setConfirmRemove] = useState(false);
  const cardRef = useRef(null);
  const done = exercise.sets.filter((s) => s.done);
  const numbers = setNumbers(exercise.sets);

  // al abrirse (o al pasar solo al siguiente ejercicio) se centra en pantalla
  useEffect(() => {
    if (open) cardRef.current?.scrollIntoView?.({ block: 'nearest', behavior: 'smooth' });
  }, [open]);
  const update = (fn) => app.setDraft((d) => fn(d));

  if (!open) {
    return (
      <li class="card collapsed">
        <button type="button" class="card-toggle" onClick={onOpen}>
          <strong>{exercise.exerciseName}</strong>
          <small>
            {done.length ? summarizeSets(done) : 'Sin series'}
            {exercise.sets.length > done.length && ` · faltan ${exercise.sets.length - done.length}`}
          </small>
        </button>
      </li>
    );
  }

  return (
    <li class="card open" ref={cardRef}>
      <div class="card-head">
        <h3>{exercise.exerciseName}</h3>
        {confirmRemove ? (
          <button type="button" class="danger small" onClick={() => update((d) => removeExercise(d, index))}>¿Quitar?</button>
        ) : (
          <button type="button" class="icon-btn" aria-label="Quitar ejercicio" onClick={() => setConfirmRemove(true)}>🗑</button>
        )}
      </div>
      {previous && (
        <p class="hint">Última vez ({daysAgo(previous.startedAt)}): {summarizeSets(previous.sets)}</p>
      )}
      <SuggestionHint suggestion={suggestion} />
      {newRecords(exercise.sets, record).map((r) => (
        <p key={r.kind} class="record-badge">🏆 {r.kind === 'e1rm' ? `Nuevo récord de 1RM estimado: ${formatKg(r.value)} kg` : `Nunca habías movido ${formatKg(r.value)} kg aquí`}</p>
      ))}
      <ol class="sets">
        {exercise.sets.map((s, i) => (
          <li key={s.id} class={`${s.done ? 'done' : 'planned'} ${editing === i ? 'editing' : ''}`}>
            <button type="button" disabled={!s.done} onClick={() => setEditing(editing === i ? null : i)}>
              <span class="set-n">{numbers[i] ?? 'C'}</span>
              <span class="set-main">
                {numbers[i] == null && <span class="tag">calentamiento</span>}
                {formatKg(s.weightKg)} kg × {s.reps}
              </span>
              <span class="set-rir">{s.done ? (s.rir != null ? `RIR ${s.rir}` : '✓') : 'previsto'}</span>
            </button>
          </li>
        ))}
      </ol>
      <SetEditor
        exercise={exercise}
        editing={editing}
        onLog={(v) => {
          update((d) => logSet(d, index, v));
          // si era la última serie prevista, se abre el siguiente ejercicio
          const planned = exercise.sets.filter((s) => !s.done).length;
          if (planned === 1) onCompleted();
        }}
        onSave={(v) => { update((d) => updateSet(d, index, editing, v)); setEditing(null); }}
        onDelete={() => { update((d) => removeSet(d, index, editing)); setEditing(null); }}
        onCancel={() => setEditing(null)}
      />
    </li>
  );
}

function FinishSheet({ app, onClose }) {
  const [rpe, setRpe] = useState(null);
  const [notes, setNotes] = useState('');
  const [confirmDiscard, setConfirmDiscard] = useState(false);
  const count = doneCount(app.draft);
  const effective = effectiveCount(app.draft);
  const warmups = count - effective;

  return (
    <Sheet title="Terminar sesión" onClose={onClose}>
      <p>
        {effective} series efectivas
        {warmups > 0 && ` y ${warmups} de calentamiento`} en {formatDuration((Date.now() - Date.parse(app.draft.startedAt)) / 1000)}.
      </p>
      <p class="hint">El calentamiento sólo suma al tiempo de la sesión: no cuenta en series, volumen, récords ni sugerencias.</p>
      <p class="hint">¿Cómo de dura ha sido? (RPE de la sesión, opcional)</p>
      <div class="chips">
        {[...Array(10)].map((_, i) => (
          <button type="button" key={i} class={`chip ${rpe === i + 1 ? 'on' : ''}`} onClick={() => setRpe(rpe === i + 1 ? null : i + 1)}>{i + 1}</button>
        ))}
      </div>
      <textarea rows={2} placeholder="Notas (opcional)" value={notes} onInput={(e) => setNotes(e.currentTarget.value)} />
      <button
        type="button"
        class="primary big"
        disabled={!count}
        onClick={() => app.finishDraft({ sessionRpe: rpe, notes: notes.trim() || null })}
      >
        Guardar y terminar
      </button>
      {confirmDiscard ? (
        <button type="button" class="danger" onClick={app.discardDraft}>Sí, descartar la sesión entera</button>
      ) : (
        <button type="button" class="link" onClick={() => setConfirmDiscard(true)}>Descartar sesión</button>
      )}
    </Sheet>
  );
}

export function Workout({ app, insights }) {
  const { draft } = app;
  const [openIndex, setOpenIndex] = useState(0);
  const [sheet, setSheet] = useState(null);
  const now = useNow();

  const pastHistory = useMemo(() => app.history.filter((s) => s.id !== draft?.id), [app.history, draft?.id]);

  if (!draft) return <StartScreen app={app} insights={insights} />;

  const lastSet = lastPerformedAt(draft);
  const count = effectiveCount(draft);

  return (
    <div class="workout">
      <div class="session-head">
        <input
          class="session-label"
          value={draft.label ?? ''}
          placeholder="Sesión"
          aria-label="Etiqueta de la sesión"
          onChange={(e) => app.setDraft({ ...draft, label: e.currentTarget.value.trim() || null })}
        />
        <div class="session-stats">
          <span>⏱ {formatDuration((now - Date.parse(draft.startedAt)) / 1000)}</span>
          {lastSet && <span class="rest">Descanso {formatDuration((now - Date.parse(lastSet)) / 1000)}</span>}
          <span>{count} series</span>
        </div>
      </div>

      {draft.exercises.length === 0 && (
        <p class="empty">Añade el primer ejercicio o escribe la sesión con texto rápido.</p>
      )}

      <ul class="cards">
        {draft.exercises.map((e, i) => (
          <ExerciseCard
            key={e.id}
            app={app}
            exercise={e}
            index={i}
            open={openIndex === i}
            onOpen={() => setOpenIndex(i)}
            onCompleted={() => i + 1 < draft.exercises.length && setOpenIndex(i + 1)}
            previous={lastPerformance(pastHistory, e.exerciseId)}
            suggestion={e.suggestion}
            record={e.record}
          />
        ))}
      </ul>

      <div class="actions">
        <button type="button" onClick={() => setSheet('picker')}>＋ Ejercicio</button>
        <button type="button" onClick={() => setSheet('quick')}>✎ Texto rápido</button>
        <button type="button" class="primary" onClick={() => setSheet('finish')}>Terminar</button>
      </div>

      {sheet === 'picker' && (
        <ExercisePicker
          app={app}
          onClose={() => setSheet(null)}
          onPick={(ex) => {
            const prev = lastPerformance(pastHistory, ex.exerciseId);
            const plan = applySuggestion(prev?.sets.filter((s) => s.setType !== 'calentamiento'),
              suggestionFor(insights?.suggestions, ex.exerciseId, pastHistory));
            app.setDraft(annotate(addExercise(draft, ex, plan), insights, pastHistory));
            setOpenIndex(draft.exercises.length);
            setSheet(null);
          }}
        />
      )}
      {sheet === 'quick' && <QuickEntry app={app} onClose={() => setSheet(null)} />}
      {sheet === 'finish' && <FinishSheet app={app} onClose={() => setSheet(null)} />}
    </div>
  );
}
