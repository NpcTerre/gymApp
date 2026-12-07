import { useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { daysAgo, formatDuration } from '../format.js';
import {
  addExercise, doneCount, formatKg, labelsFromHistory, lastPerformance, lastPerformedAt, logSet,
  newSession, removeExercise, removeSet, repeatFrom, suggestNext, summarizeSets, updateSet,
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

/** Pantalla sin sesión en curso: repetir una anterior (lo habitual) o empezar de cero. */
function StartScreen({ app }) {
  const [label, setLabel] = useState('');
  const templates = useMemo(() => labelsFromHistory(app.history).slice(0, 6), [app.history]);
  const last = app.history[0];

  return (
    <div class="start">
      {templates.length > 0 && (
        <section>
          <h2>Repetir sesión</h2>
          <p class="hint">Mismos ejercicios y pesos que la última vez. Sólo corriges lo que cambie.</p>
          <ul class="template-list">
            {templates.map((s) => (
              <li key={s.id}>
                <button type="button" class="template" onClick={() => app.setDraft(repeatFrom(s))}>
                  <strong>{s.label}</strong>
                  <small>{daysAgo(s.startedAt)} · {s.exercises.length} ejercicios</small>
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}
      {last && !last.label && (
        <button type="button" class="template" onClick={() => app.setDraft(repeatFrom(last))}>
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
  const setNumber = editing != null ? editing + 1 : doneSets + 1;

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
          ✓ Serie {setNumber} · {formatKg(v.weightKg)} kg × {v.reps}
        </button>
      ) : (
        <div class="row">
          <button type="button" class="danger" onClick={onDelete}>Borrar</button>
          <button type="button" onClick={onCancel}>Cancelar</button>
          <button type="button" class="primary" onClick={() => onSave(v)}>Guardar serie {setNumber}</button>
        </div>
      )}
    </div>
  );
}

function ExerciseCard({ app, exercise, index, open, onOpen, onCompleted, previous }) {
  const [editing, setEditing] = useState(null);
  const [confirmRemove, setConfirmRemove] = useState(false);
  const cardRef = useRef(null);
  const done = exercise.sets.filter((s) => s.done);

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
      <ol class="sets">
        {exercise.sets.map((s, i) => (
          <li key={s.id} class={`${s.done ? 'done' : 'planned'} ${editing === i ? 'editing' : ''}`}>
            <button type="button" disabled={!s.done} onClick={() => setEditing(editing === i ? null : i)}>
              <span class="set-n">{i + 1}</span>
              <span class="set-main">
                {s.setType === 'calentamiento' && <span class="tag">C</span>}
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

  return (
    <Sheet title="Terminar sesión" onClose={onClose}>
      <p>{count} series apuntadas.</p>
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

export function Workout({ app }) {
  const { draft } = app;
  const [openIndex, setOpenIndex] = useState(0);
  const [sheet, setSheet] = useState(null);
  const now = useNow();

  const pastHistory = useMemo(() => app.history.filter((s) => s.id !== draft?.id), [app.history, draft?.id]);

  if (!draft) return <StartScreen app={app} />;

  const lastSet = lastPerformedAt(draft);
  const count = doneCount(draft);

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
            app.setDraft(addExercise(draft, ex, prev?.sets.filter((s) => s.setType !== 'calentamiento')));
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
