import { describe, expect, it } from 'vitest';
import {
  addDoneSets, addExercise, currentExercise, doneCount, effectiveCount, labelsFromHistory, lastPerformance, logSet, moveExercise, msUntilAutoClose, newSession,
  nextPending, nextSetNumber, repeatFrom, sessionEnd, sessionSeconds, setNumbers, suggestNext, summarizeSets, toPayload, updateSet,
} from '../src/session.js';

const previous = {
  id: 'old',
  label: 'Empuje',
  startedAt: '2026-12-01T17:00:00Z',
  exercises: [
    {
      exerciseId: 1,
      exerciseName: 'Press banca con barra',
      sets: [
        { setType: 'efectiva', weightKg: 60, reps: 8, rir: 2 },
        { setType: 'efectiva', weightKg: 60, reps: 7, rir: 1 },
      ],
    },
  ],
};

describe('repetir sesión', () => {
  it('copia ejercicios y pesos como plan, con ids nuevos y sin RIR', () => {
    const d = repeatFrom(previous);
    expect(d.id).not.toBe('old');
    expect(d.label).toBe('Empuje');
    expect(d.exercises[0].sets).toHaveLength(2);
    expect(d.exercises[0].sets.every((s) => !s.done && s.rir === null)).toBe(true);
    expect(doneCount(d)).toBe(0);
  });

  it('una serie igual que la última vez es un solo toque', () => {
    let d = repeatFrom(previous);
    d = logSet(d, 0, suggestNext(d.exercises[0]));
    expect(d.exercises[0].sets[0]).toMatchObject({ weightKg: 60, reps: 8, done: true });
    // la siguiente sugerencia es la segunda serie planeada
    expect(suggestNext(d.exercises[0])).toMatchObject({ weightKg: 60, reps: 7 });
  });

  it('corregir sólo lo que cambió', () => {
    let d = repeatFrom(previous);
    d = logSet(d, 0, { ...suggestNext(d.exercises[0]), weightKg: 62.5 });
    expect(d.exercises[0].sets[0].weightKg).toBe(62.5);
    expect(d.exercises[0].sets[1].weightKg).toBe(60);
  });
});

describe('payload para el servidor', () => {
  it('manda sólo lo hecho y quita ejercicios sin series', () => {
    let d = repeatFrom(previous);
    d = addExercise(d, { exerciseId: 9, name: 'Fondos' });
    d = logSet(d, 0, { weightKg: 60, reps: 8, rir: 2 });
    const p = toPayload(d);
    expect(p.exercises).toHaveLength(1);
    expect(p.exercises[0].sets).toHaveLength(1);
    expect(p.exercises[0].sets[0]).not.toHaveProperty('done');
    expect(p.exercises[0].sets[0].rir).toBe(2);
  });

  it('cuando se acaba el plan, las series se añaden al final', () => {
    let d = addExercise(newSession(), { exerciseId: 1, name: 'Press' });
    expect(suggestNext(d.exercises[0])).toMatchObject({ weightKg: 0, reps: 8 });
    d = logSet(d, 0, { weightKg: 40, reps: 10 });
    d = logSet(d, 0, suggestNext(d.exercises[0]));
    expect(d.exercises[0].sets.map((s) => s.weightKg)).toEqual([40, 40]);
  });

  it('valida los valores (reps ≥ 1, peso ≥ 0)', () => {
    let d = addExercise(newSession(), { exerciseId: 1, name: 'Press' });
    d = logSet(d, 0, { weightKg: -5, reps: 0 });
    d = updateSet(d, 0, 0, { weightKg: '52.5' });
    expect(d.exercises[0].sets[0]).toMatchObject({ weightKg: 52.5, reps: 1 });
  });
});

describe('entrada rápida', () => {
  it('sustituye el plan del ejercicio por las series escritas y guarda el texto original', () => {
    let d = repeatFrom(previous);
    d = addDoneSets(d, { exerciseId: 1, name: 'Press banca con barra' }, [
      { weightKg: 40, reps: 10, type: 'calentamiento', raw: 'c40-10' },
      { weightKg: 50, reps: 8, rir: null, type: 'efectiva', raw: '50-8' },
    ]);
    expect(d.exercises).toHaveLength(1);
    expect(d.exercises[0].sets.map((s) => [s.setType, s.weightKg, s.rawInput])).toEqual([
      ['calentamiento', 40, 'c40-10'],
      ['efectiva', 50, '50-8'],
    ]);
  });
});

describe('historial', () => {
  const history = [
    previous,
    { ...previous, id: 'b', label: 'empuje', startedAt: '2026-12-05T17:00:00Z',
      exercises: [{ exerciseId: 1, exerciseName: 'Press', sets: [{ setType: 'efectiva', weightKg: 62.5, reps: 6 }] }] },
    { ...previous, id: 'c', label: 'Pierna', startedAt: '2026-12-03T17:00:00Z', exercises: [{ exerciseId: 4, exerciseName: 'Sentadilla', sets: [] }] },
  ];

  it('agrupa etiquetas sin distinguir mayúsculas, la más reciente primero', () => {
    expect(labelsFromHistory(history).map((s) => s.id)).toEqual(['b', 'c']);
  });

  it('última vez que se hizo un ejercicio', () => {
    expect(lastPerformance(history, 1).sets[0].weightKg).toBe(62.5);
    expect(lastPerformance(history, 99)).toBeNull();
  });

  it('resume series iguales', () => {
    expect(summarizeSets([
      { setType: 'calentamiento', weightKg: 40, reps: 10 },
      { setType: 'efectiva', weightKg: 60, reps: 8 },
      { setType: 'efectiva', weightKg: 60, reps: 8 },
      { setType: 'efectiva', weightKg: 57.5, reps: 7 },
    ])).toBe('c40×10, 60×8 ×2, 57,5×7');
  });
});

describe('series de calentamiento', () => {
  const c = (done = true) => ({ setType: 'calentamiento', weightKg: 20, reps: 10, done });
  const e = (done = true) => ({ setType: 'efectiva', weightKg: 60, reps: 8, done });

  it('no cuentan como series efectivas, ni en el borrador ni en el historial', () => {
    const draft = { exercises: [{ sets: [c(), c(), e(), e(), e(false)] }, { sets: [c(), e()] }] };
    expect(effectiveCount(draft)).toBe(3);
    expect(doneCount(draft)).toBe(6);
    // las sesiones del servidor no llevan "done": todo lo que traen está hecho
    const fromServer = { exercises: [{ sets: [{ setType: 'calentamiento' }, { setType: 'efectiva' }, { setType: 'backoff' }] }] };
    expect(effectiveCount(fromServer)).toBe(2);
  });

  it('no llevan número: la serie 1 es la primera efectiva', () => {
    expect(setNumbers([c(), c(), e(), e(), e(false)])).toEqual([null, null, 1, 2, 3]);
    expect(nextSetNumber([c(), c()])).toBe(1);
    expect(nextSetNumber([c(), e(), e(false), e(false)])).toBe(2);
  });

  it('sí suman al tiempo total de la sesión', () => {
    expect(sessionSeconds({ startedAt: '2026-12-14T17:00:00Z', endedAt: '2026-12-14T18:05:00Z' })).toBe(3900);
    expect(sessionSeconds({ startedAt: '2026-12-14T17:00:00Z', endedAt: null })).toBeNull();
  });
});

describe('orden de los ejercicios', () => {
  const names = (d) => d.exercises.map((e) => e.exerciseName).join(' ');
  const session = () => ['A', 'B', 'C'].reduce(
    (d, name, i) => addExercise(d, { exerciseId: i + 1, name }), newSession('Pecho'));

  it('añade al final, al principio o en medio', () => {
    const warmup = { exerciseId: 9, name: 'Cinta' };
    expect(names(addExercise(session(), warmup))).toBe('A B C Cinta');
    expect(names(addExercise(session(), warmup, [], 0))).toBe('Cinta A B C');
    expect(names(addExercise(session(), warmup, [], 2))).toBe('A B Cinta C');
  });

  it('mueve hacia arriba y hacia abajo sin perder lo apuntado', () => {
    const d = logSet(session(), 2, { weightKg: 20, reps: 10 });
    const up = moveExercise(d, 2, 0);
    expect(names(up)).toBe('C A B');
    expect(up.exercises[0]).toBe(d.exercises[2]);
    expect(names(moveExercise(d, 0, 1))).toBe('B A C');
    expect(names(d)).toBe('A B C');
  });

  it('no se sale de la lista y, si no cambia nada, devuelve la misma sesión', () => {
    const d = session();
    expect(names(moveExercise(d, 0, 9))).toBe('B C A');
    expect(moveExercise(d, 0, -1)).toBe(d);
    expect(moveExercise(d, 1, 1)).toBe(d);
  });

  it('el orden nuevo es el que se envía al servidor', () => {
    let d = logSet(session(), 0, { weightKg: 60, reps: 8 });
    d = logSet(d, 2, { weightKg: 20, reps: 10 });
    expect(toPayload(moveExercise(d, 2, 0)).exercises.map((e) => e.exerciseId)).toEqual([3, 1]);
  });

  it('el ejercicio actual es el de la última serie apuntada', () => {
    let d = session();
    expect(currentExercise(d).exerciseName).toBe('A');
    d = logSet(d, 2, { weightKg: 20, reps: 10 }, new Date('2026-12-22T10:00:00Z'));
    d = logSet(d, 1, { weightKg: 20, reps: 10 }, new Date('2026-12-22T10:05:00Z'));
    expect(currentExercise(d).exerciseName).toBe('B');
    expect(currentExercise(newSession())).toBeNull();
  });

  it('al completar uno pasa al siguiente que no esté hecho', () => {
    const d = logSet(session(), 1, { weightKg: 20, reps: 10 });
    expect(nextPending(d, 0).exerciseName).toBe('C');
    expect(nextPending(d, 2)).toBeNull();
  });
});

describe('máximo de 3 horas', () => {
  const start = new Date('2026-12-28T17:00:00.000Z');
  const at = (hhmm) => new Date(`2026-12-28T${hhmm}:00.000Z`);
  const session = (...times) => times.reduce(
    (d, t) => logSet(d, 0, { weightKg: 60, reps: 8 }, t),
    addExercise(newSession('Pecho', start), { exerciseId: 1, name: 'Press' }));

  it('se cierra justo a las 3 horas de empezar', () => {
    expect(msUntilAutoClose(session(), at('19:59'))).toBe(60_000);
    expect(msUntilAutoClose(session(), at('20:00'))).toBe(0);
    expect(msUntilAutoClose(session(), new Date('2026-12-30T09:00:00Z'))).toBe(0);
  });

  it('dentro del límite termina a la hora en que se pulsa Terminar', () => {
    expect(sessionEnd(session(at('17:10')), at('18:15'))).toBe(at('18:15').toISOString());
  });

  it('si se olvidó, termina en la última serie', () => {
    expect(sessionEnd(session(at('17:10'), at('18:05')), new Date('2026-12-30T09:00:00Z'))).toBe(at('18:05').toISOString());
  });

  it('nunca pasa de 3 horas ni acaba antes de empezar', () => {
    const late = new Date('2026-12-29T09:00:00Z');
    expect(sessionEnd(session(at('17:10'), new Date('2026-12-29T08:00:00Z')), late)).toBe(at('20:00').toISOString());
    expect(sessionEnd(session(), late)).toBe(at('20:00').toISOString());
    expect(sessionEnd(session(at('16:50')), late)).toBe(start.toISOString());
  });
});
