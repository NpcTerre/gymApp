// Lógica de la sesión en curso, sin interfaz: funciones puras que reciben una
// sesión y devuelven otra. Así se pueden testear sin navegador.
//
// La sesión en curso ("borrador") tiene la misma forma que SessionDto del
// backend, con un campo extra por serie: done. Las series con done = false son
// el plan (lo que hiciste la última vez) y no se envían al servidor.
import { uuid } from './ids.js';
import { normalize } from './search.js';

export const DEFAULT_REPS = 8;

/** Lo máximo que dura un entreno: pasado este tiempo la app lo cierra sola (el servidor aplica el mismo tope). */
export const MAX_SESSION_MS = 3 * 60 * 60 * 1000;

export function newSession(label = '', now = new Date()) {
  return {
    id: uuid(),
    label: label.trim() || null,
    startedAt: now.toISOString(),
    endedAt: null,
    sessionRpe: null,
    notes: null,
    exercises: [],
  };
}

function plannedFrom(sets) {
  return (sets ?? []).map((s) => ({
    id: uuid(),
    setType: s.setType ?? 'efectiva',
    weightKg: Number(s.weightKg),
    reps: s.reps,
    rir: null,
    rawInput: null,
    performedAt: null,
    done: false,
  }));
}

/**
 * "Repetir sesión": mismos ejercicios y pesos que la anterior, como plan.
 * adjust(exerciseId, sets) permite cambiar el plan de cada ejercicio (la app
 * lo usa para aplicar la sugerencia de carga).
 */
export function repeatFrom(previous, now = new Date(), adjust = null) {
  const draft = newSession(previous.label ?? '', now);
  draft.exercises = previous.exercises.map((e) => ({
    id: uuid(),
    exerciseId: e.exerciseId,
    exerciseName: e.exerciseName,
    notes: null,
    sets: plannedFrom(adjust ? adjust(e.exerciseId, e.sets) : e.sets),
  }));
  return draft;
}

/**
 * Añade un ejercicio (al final, o en la posición `at`); si se conoce la última
 * vez que se hizo, la usa como plan.
 */
export function addExercise(draft, exercise, lastSets = [], at = draft.exercises.length) {
  const added = {
    id: uuid(),
    exerciseId: exercise.exerciseId,
    exerciseName: exercise.name ?? exercise.exerciseName,
    notes: null,
    sets: plannedFrom(lastSets),
  };
  return {
    ...draft,
    exercises: [...draft.exercises.slice(0, at), added, ...draft.exercises.slice(at)],
  };
}

/** Cambia un ejercicio de posición; el resto conserva su orden. */
export function moveExercise(draft, from, to) {
  const target = Math.max(0, Math.min(draft.exercises.length - 1, to));
  if (from === target || !draft.exercises[from]) return draft;
  const exercises = [...draft.exercises];
  const [moved] = exercises.splice(from, 1);
  exercises.splice(target, 0, moved);
  return { ...draft, exercises };
}

export function removeExercise(draft, exIndex) {
  return { ...draft, exercises: draft.exercises.filter((_, i) => i !== exIndex) };
}

/** Valores con los que se rellena el editor: lo planeado, si no la última serie hecha. */
export function suggestNext(exercise) {
  const planned = exercise.sets.find((s) => !s.done);
  if (planned) return { weightKg: planned.weightKg, reps: planned.reps, rir: null, setType: planned.setType };
  const done = exercise.sets.filter((s) => s.done);
  const last = done[done.length - 1];
  if (last) return { weightKg: last.weightKg, reps: last.reps, rir: last.rir, setType: 'efectiva' };
  return { weightKg: 0, reps: DEFAULT_REPS, rir: null, setType: 'efectiva' };
}

function mapExercise(draft, exIndex, fn) {
  return { ...draft, exercises: draft.exercises.map((e, i) => (i === exIndex ? fn(e) : e)) };
}

function cleanValues(v) {
  return {
    setType: v.setType ?? 'efectiva',
    weightKg: Math.max(0, Math.round(Number(v.weightKg) * 100) / 100),
    reps: Math.max(1, Math.round(Number(v.reps))),
    rir: v.rir == null || v.rir === '' ? null : Number(v.rir),
  };
}

/** Apunta una serie: ocupa el primer hueco planeado o se añade al final. */
export function logSet(draft, exIndex, values, now = new Date()) {
  const clean = { ...cleanValues(values), performedAt: now.toISOString(), done: true };
  return mapExercise(draft, exIndex, (e) => {
    const i = e.sets.findIndex((s) => !s.done);
    if (i === -1) {
      return { ...e, sets: [...e.sets, { id: uuid(), rawInput: null, ...clean }] };
    }
    return { ...e, sets: e.sets.map((s, j) => (j === i ? { ...s, ...clean } : s)) };
  });
}

/** Añade series ya hechas de golpe (entrada rápida por texto). */
export function addDoneSets(draft, exercise, sets, now = new Date()) {
  const withExercise = draft.exercises.some((e) => e.exerciseId === exercise.exerciseId)
    ? draft
    : addExercise(draft, exercise);
  const exIndex = withExercise.exercises.findIndex((e) => e.exerciseId === exercise.exerciseId);
  return mapExercise(withExercise, exIndex, (e) => ({
    ...e,
    // las series planeadas de ese ejercicio se sustituyen por las escritas
    sets: [
      ...e.sets.filter((s) => s.done),
      ...sets.map((s) => ({
        id: uuid(),
        ...cleanValues({ ...s, setType: s.type ?? s.setType }),
        rawInput: s.raw ?? null,
        performedAt: now.toISOString(),
        done: true,
      })),
    ],
  }));
}

export function updateSet(draft, exIndex, setIndex, values) {
  return mapExercise(draft, exIndex, (e) => ({
    ...e,
    sets: e.sets.map((s, j) => (j === setIndex ? { ...s, ...cleanValues({ ...s, ...values }) } : s)),
  }));
}

export function removeSet(draft, exIndex, setIndex) {
  return mapExercise(draft, exIndex, (e) => ({ ...e, sets: e.sets.filter((_, j) => j !== setIndex) }));
}

export function doneCount(draft) {
  return draft.exercises.reduce((n, e) => n + e.sets.filter((s) => s.done).length, 0);
}

/**
 * Serie que cuenta como trabajo: todas menos las de calentamiento. El
 * calentamiento se apunta (y suma al tiempo de la sesión), pero no entra en
 * el número de series, el volumen, los récords ni las sugerencias de carga.
 */
export function isEffective(set) {
  return set.setType !== 'calentamiento';
}

/** Series efectivas hechas en una sesión (borrador o del historial). */
export function effectiveCount(session) {
  return session.exercises.reduce(
    (n, e) => n + e.sets.filter((s) => s.done !== false && isEffective(s)).length, 0);
}

/** Número de cada serie en pantalla: el calentamiento no lleva (null) y las efectivas van 1, 2, 3... */
export function setNumbers(sets) {
  let n = 0;
  return sets.map((s) => (isEffective(s) ? ++n : null));
}

/** Número que tendría la siguiente serie efectiva que se apunte (ocupa el primer hueco previsto). */
export function nextSetNumber(sets) {
  const slot = sets.findIndex((s) => !s.done);
  const before = slot === -1 ? sets : sets.slice(0, slot);
  return before.filter(isEffective).length + 1;
}

/** Duración total de una sesión terminada, calentamiento incluido, en segundos (o null). */
export function sessionSeconds(session) {
  if (!session.startedAt || !session.endedAt) return null;
  const s = (Date.parse(session.endedAt) - Date.parse(session.startedAt)) / 1000;
  return Number.isFinite(s) && s > 0 ? s : null;
}

export function lastPerformedAt(draft) {
  let last = null;
  for (const e of draft.exercises) {
    for (const s of e.sets) {
      if (s.done && s.performedAt && (!last || s.performedAt > last)) last = s.performedAt;
    }
  }
  return last;
}

/** Milisegundos que le quedan a la sesión antes de cerrarse sola (0 = ya toca). */
export function msUntilAutoClose(draft, now = new Date()) {
  return Math.max(0, Date.parse(draft.startedAt) + MAX_SESSION_MS - now.getTime());
}

/**
 * Hora de fin de la sesión. Si se ha pasado del máximo es que se quedó abierta:
 * se toma la última serie apuntada, y nunca más de 3 horas desde el inicio.
 */
export function sessionEnd(draft, now = new Date()) {
  if (msUntilAutoClose(draft, now) > 0) return now.toISOString();
  const start = Date.parse(draft.startedAt);
  const limit = start + MAX_SESSION_MS;
  const last = lastPerformedAt(draft);
  return new Date(last ? Math.min(Math.max(Date.parse(last), start), limit) : limit).toISOString();
}

/** Ejercicio por el que vas: el de la última serie apuntada o, si no hay ninguna, el primero. */
export function currentExercise(draft) {
  const last = lastPerformedAt(draft);
  return draft.exercises.find((e) => last && e.sets.some((s) => s.done && s.performedAt === last))
    ?? draft.exercises[0] ?? null;
}

/** Siguiente ejercicio (hacia abajo) al que le falta algo por hacer. */
export function nextPending(draft, exIndex) {
  return draft.exercises.slice(exIndex + 1)
    .find((e) => e.sets.length === 0 || e.sets.some((s) => !s.done)) ?? null;
}

/** Lo que se manda a PUT /api/sessions/{id}: sólo lo hecho, sin campos del cliente. */
export function toPayload(draft) {
  return {
    id: draft.id,
    label: draft.label,
    startedAt: draft.startedAt,
    endedAt: draft.endedAt,
    sessionRpe: draft.sessionRpe,
    notes: draft.notes,
    exercises: draft.exercises
      .map((e) => ({
        id: e.id,
        exerciseId: e.exerciseId,
        notes: e.notes,
        sets: e.sets
          .filter((s) => s.done)
          .map(({ done, ...s }) => s),
      }))
      .filter((e) => e.sets.length > 0),
  };
}

/** Series de la última sesión (más reciente) en la que aparece el ejercicio. */
export function lastPerformance(history, exerciseId) {
  const sorted = [...history].sort((a, b) => (a.startedAt < b.startedAt ? 1 : -1));
  for (const s of sorted) {
    const e = s.exercises.find((x) => x.exerciseId === exerciseId);
    if (e && e.sets.length) return { startedAt: s.startedAt, sets: e.sets };
  }
  return null;
}

/** Etiquetas usadas ("Empuje", "Pierna"...), cada una con su sesión más reciente. */
export function labelsFromHistory(history) {
  const seen = new Map();
  const sorted = [...history].sort((a, b) => (a.startedAt < b.startedAt ? 1 : -1));
  for (const s of sorted) {
    if (!s.label || !s.exercises.length) continue;
    const key = normalize(s.label);
    if (!seen.has(key)) seen.set(key, s);
  }
  return [...seen.values()];
}

/** Ejercicios en orden de uso reciente, sin repetir. */
export function recentExercises(history) {
  const seen = new Map();
  const sorted = [...history].sort((a, b) => (a.startedAt < b.startedAt ? 1 : -1));
  for (const s of sorted) {
    for (const e of s.exercises) {
      if (!seen.has(e.exerciseId)) seen.set(e.exerciseId, { exerciseId: e.exerciseId, name: e.exerciseName });
    }
  }
  return [...seen.values()];
}

const kgFormat = new Intl.NumberFormat('es-ES', { maximumFractionDigits: 2 });

export function formatKg(kg) {
  return kgFormat.format(Number(kg));
}

/** "60×8 ×2, 57,5×7": resumen compacto de una lista de series. */
export function summarizeSets(sets) {
  const parts = [];
  for (const s of sets) {
    const txt = `${s.setType === 'calentamiento' ? 'c' : ''}${formatKg(s.weightKg)}×${s.reps}`;
    const prev = parts[parts.length - 1];
    if (prev && prev.txt === txt) prev.n++;
    else parts.push({ txt, n: 1 });
  }
  return parts.map((p) => (p.n > 1 ? `${p.txt} ×${p.n}` : p.txt)).join(', ');
}
