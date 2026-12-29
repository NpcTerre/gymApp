import { useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { useDragReorder } from '../drag-reorder.js';
import { daysAgo, formatDay, formatDuration } from '../format.js';
import { actionOf, applySuggestion, isAssisted, loadText, newRecords, suggestionFor, suggestionText } from '../insights.js';
import {
  addExercise, currentExercise, doneCount, effectiveCount, formatKg, labelsFromHistory, lastPerformance, logSet,
  moveExercise, newSession, nextPending, nextSetNumber, removeExercise, removeSet, repeatFrom, sessionSeconds, setNumbers, suggestNext, summarizeSets,
  updateSet,
} from '../session.js';
import { ExercisePicker } from './ExercisePicker.jsx';
import { QuickEntry } from './QuickEntry.jsx';
import { Sheet } from './Sheet.jsx';
import { Stepper } from './Stepper.jsx';

const RIR_OPTIONS = [0, 1, 2, 3, 4];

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

/** La sesión anterior se quedó abierta y la app la cerró al llegar a las 3 horas. */
function AutoClosedNotice({ closed, onDismiss }) {
  const seconds = sessionSeconds(closed);
  return (
    <section class="insight" role="status">
      <p>
        Tu entreno {closed.label ? `“${closed.label}” ` : ''}del {formatDay(closed.startedAt)} se quedó abierto y se ha
        cerrado solo al pasar de 3 horas.{' '}
        {closed.saved
          ? `Tus series están guardadas${seconds != null ? ` y cuenta hasta la última: ${formatDuration(seconds)}` : ''}.`
          : 'No tenía ninguna serie apuntada, así que no se ha guardado.'}
      </p>
      <button type="button" class="small" onClick={onDismiss}>Entendido</button>
    </section>
  );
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
      {app.autoClosed && <AutoClosedNotice closed={app.autoClosed} onDismiss={app.dismissAutoClosed} />}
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
function SetEditor({ exercise, loadType, editing, onLog, onSave, onDelete, onCancel }) {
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
        <Stepper label={isAssisted(loadType) ? 'Asistencia' : 'Peso'} suffix="kg" value={v.weightKg} step={2.5} onChange={(weightKg) => setV({ ...v, weightKg })} />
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
          ✓ {setLabel} · {loadText(v.weightKg, loadType)} × {v.reps}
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
  const a = actionOf(suggestion);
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

function recordText({ kind, value }) {
  if (kind === 'e1rm') return `Nuevo récord de 1RM estimado: ${formatKg(value)} kg`;
  if (kind === 'asistencia') return value === 0 ? 'Primera vez sin asistencia' : `Nunca lo habías hecho con tan poca asistencia: ${formatKg(value)} kg`;
  return `Nunca habías movido ${formatKg(value)} kg aquí`;
}

/** Asa para arrastrar. Si se toca sin arrastrar, enseña los botones de mover. */
function DragHandle({ name, position, total, expanded, events }) {
  return (
    <button
      type="button"
      class="drag-handle"
      aria-label={`Mover ${name}, posición ${position} de ${total}`}
      aria-expanded={expanded}
      {...events}
    >
      <svg viewBox="0 0 12 20" width="12" height="20" aria-hidden="true">
        {[4, 10, 16].map((y) => [3, 9].map((x) => <circle key={`${x}-${y}`} cx={x} cy={y} r="1.6" />))}
      </svg>
    </button>
  );
}

/** Lo mismo que arrastrar, pero con botones. */
function MoveButtons({ index, total, onMove }) {
  const ref = useRef(null);
  const move = (e, to) => {
    const pressed = e.currentTarget;
    onMove(index, to);
    // al cambiar de sitio la tarjeta se pierde el foco: se devuelve para poder seguir pulsando
    requestAnimationFrame(() => {
      (pressed.disabled ? ref.current?.querySelector('button:not(:disabled)') : pressed)?.focus({ preventScroll: true });
    });
  };
  return (
    <div class="move-buttons" role="group" aria-label="Cambiar de posición" ref={ref}>
      <button type="button" disabled={index === 0} onClick={(e) => move(e, 0)}>⤒ Primero</button>
      <button type="button" disabled={index === 0} onClick={(e) => move(e, index - 1)}>↑ Subir</button>
      <button type="button" disabled={index === total - 1} onClick={(e) => move(e, index + 1)}>↓ Bajar</button>
    </div>
  );
}

function ExerciseCard({
  app, exercise, index, open, onOpen, onCompleted, onRemove, previous, suggestion, record,
  handle, moveButtons, dragged, style,
}) {
  const [editing, setEditing] = useState(null);
  const [confirmRemove, setConfirmRemove] = useState(false);
  const cardRef = useRef(null);
  const loadType = app.catalog.find((e) => e.exerciseId === exercise.exerciseId)?.loadType;
  const done = exercise.sets.filter((s) => s.done);
  const numbers = setNumbers(exercise.sets);

  // al abrirse (o al pasar solo al siguiente ejercicio) se centra en pantalla
  useEffect(() => {
    if (open) cardRef.current?.scrollIntoView?.({ block: 'nearest', behavior: 'smooth' });
  }, [open]);
  const update = (fn) => app.setDraft((d) => fn(d));

  if (!open) {
    const missing = exercise.sets.length - done.length;
    const complete = done.length > 0 && missing === 0;
    return (
      <li class={`card collapsed ${complete ? 'complete' : ''} ${dragged ? 'dragged' : ''}`} style={style} ref={cardRef}>
        <div class="card-head">
          {handle}
          <button type="button" class="card-toggle" aria-expanded="false" onClick={onOpen}>
            <strong>{exercise.exerciseName}</strong>
            <small>
              {done.length ? summarizeSets(done) : 'Sin series'}
              {missing > 0 && ` · ${missing === 1 ? 'falta' : 'faltan'} ${missing}`}
            </small>
          </button>
          {complete && <span class="card-check" role="img" aria-label="Hecho">✓</span>}
        </div>
        {moveButtons}
      </li>
    );
  }

  return (
    <li class={`card open ${dragged ? 'dragged' : ''}`} style={style} ref={cardRef}>
      <div class="card-head">
        {handle}
        <h3>{exercise.exerciseName}</h3>
        {confirmRemove ? (
          <button type="button" class="danger small" onClick={onRemove}>¿Quitar?</button>
        ) : (
          <button type="button" class="icon-btn" aria-label={`Quitar ${exercise.exerciseName}`} onClick={() => setConfirmRemove(true)}>🗑</button>
        )}
      </div>
      {moveButtons}
      <div class="card-body">
        {previous && (
          <p class="hint">Última vez ({daysAgo(previous.startedAt)}): {summarizeSets(previous.sets)}</p>
        )}
        <SuggestionHint suggestion={suggestion} />
        {newRecords(exercise.sets, record).map((r) => (
          <p key={r.kind} class="record-badge">🏆 {recordText(r)}</p>
        ))}
        <ol class="sets">
          {exercise.sets.map((s, i) => (
            <li key={s.id} class={`${s.done ? 'done' : 'planned'} ${editing === i ? 'editing' : ''}`}>
              <button type="button" disabled={!s.done} onClick={() => setEditing(editing === i ? null : i)}>
                <span class="set-n">{numbers[i] ?? 'C'}</span>
                <span class="set-main">
                  {numbers[i] == null && <span class="tag">calentamiento</span>}
                  {loadText(s.weightKg, loadType)} × {s.reps}
                </span>
                <span class="set-rir">{s.done ? (s.rir != null ? `RIR ${s.rir}` : '✓') : 'previsto'}</span>
              </button>
            </li>
          ))}
        </ol>
        {isAssisted(loadType) && <p class="hint">Aquí el peso te ayuda: cuanto menos pongas, mejor.</p>}
        <SetEditor
          exercise={exercise}
          loadType={loadType}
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
      </div>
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
      <div class="chips" role="group" aria-label="RPE de la sesión">
        {[...Array(10)].map((_, i) => (
          <button type="button" key={i} class={`chip ${rpe === i + 1 ? 'on' : ''}`} aria-pressed={rpe === i + 1} onClick={() => setRpe(rpe === i + 1 ? null : i + 1)}>{i + 1}</button>
        ))}
      </div>
      <textarea rows={2} placeholder="Notas (opcional)" aria-label="Notas de la sesión" value={notes} onInput={(e) => setNotes(e.currentTarget.value)} />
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

/** Dónde se coloca el ejercicio que se va a añadir. */
function PositionChoice({ value, onChange, currentName }) {
  const options = [
    ['first', 'Al principio'],
    ['after', 'Tras el actual'],
    ['last', 'Al final'],
  ];
  return (
    <>
      <div class="segmented" role="group" aria-label="Dónde añadirlo">
        {options.map(([id, text]) => (
          <button type="button" key={id} class={value === id ? 'on' : ''} aria-pressed={value === id} onClick={() => onChange(id)}>{text}</button>
        ))}
      </div>
      {value === 'after' && <p class="hint">Irá justo después de {currentName}.</p>}
    </>
  );
}

export function Workout({ app, insights }) {
  const { draft } = app;
  // por id y no por posición: al reordenar sigue abierto el mismo ejercicio
  const [openId, setOpenId] = useState(null);
  const [movingId, setMovingId] = useState(null);
  const [addAt, setAddAt] = useState('last');
  const [announcement, setAnnouncement] = useState('');
  const [sheet, setSheet] = useState(null);
  const listRef = useRef(null);

  // si la sesión se cierra sola con un panel abierto, que no reaparezca en la siguiente
  useEffect(() => setSheet(null), [draft?.id]);

  const move = (from, to) => {
    const { exerciseName } = draft.exercises[from];
    app.setDraft((d) => moveExercise(d, from, to));
    setAnnouncement(`${exerciseName}, posición ${to + 1} de ${draft.exercises.length}`);
  };
  const drag = useDragReorder(listRef, move);

  const pastHistory = useMemo(() => app.history.filter((s) => s.id !== draft?.id), [app.history, draft?.id]);

  if (!draft) return <StartScreen app={app} insights={insights} />;

  const total = draft.exercises.length;
  const openExercise = draft.exercises.find((e) => e.id === openId) ?? currentExercise(draft);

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
      </div>
      {total > 1 && doneCount(draft) === 0 && <p class="hint">Arrastra desde los puntos para cambiar el orden, o tócalos para ver los botones.</p>}
      <p class="sr-only" aria-live="polite">{announcement}</p>

      {draft.exercises.length === 0 && (
        <p class="empty">Añade el primer ejercicio o escribe la sesión con texto rápido.</p>
      )}

      <ul class={`cards ${drag.dragging ? 'dragging' : ''}`} ref={listRef}>
        {draft.exercises.map((e, i) => (
          <ExerciseCard
            key={e.id}
            app={app}
            exercise={e}
            index={i}
            open={openExercise.id === e.id}
            onOpen={() => { setOpenId(e.id); setMovingId(null); }}
            onCompleted={() => setOpenId((nextPending(draft, i) ?? e).id)}
            onRemove={() => {
              setOpenId((draft.exercises[i + 1] ?? draft.exercises[i - 1])?.id ?? null);
              app.setDraft((d) => removeExercise(d, i));
            }}
            dragged={drag.dragIndex === i}
            style={drag.itemStyle(i)}
            handle={total > 1 && (
              <DragHandle
                name={e.exerciseName}
                position={i + 1}
                total={total}
                expanded={movingId === e.id}
                events={drag.handleProps(i, () => setMovingId(movingId === e.id ? null : e.id))}
              />
            )}
            moveButtons={total > 1 && movingId === e.id && <MoveButtons index={i} total={total} onMove={move} />}
            previous={lastPerformance(pastHistory, e.exerciseId)}
            suggestion={e.suggestion}
            record={e.record}
          />
        ))}
      </ul>

      <div class="actions">
        <button type="button" onClick={() => { setAddAt('last'); setSheet('picker'); }}>＋ Ejercicio</button>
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
            const at = { first: 0, after: draft.exercises.indexOf(openExercise) + 1, last: total }[addAt];
            const next = annotate(addExercise(draft, ex, plan, at), insights, pastHistory);
            app.setDraft(next);
            setOpenId(next.exercises[at].id);
            setMovingId(null);
            setSheet(null);
          }}
        >
          {total > 0 && <PositionChoice value={addAt} onChange={setAddAt} currentName={openExercise.exerciseName} />}
        </ExercisePicker>
      )}
      {sheet === 'quick' && <QuickEntry app={app} onClose={() => setSheet(null)} />}
      {sheet === 'finish' && <FinishSheet app={app} onClose={() => setSheet(null)} />}
    </div>
  );
}
