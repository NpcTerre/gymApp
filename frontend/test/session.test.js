import { describe, expect, it } from 'vitest';
import {
  addDoneSets, addExercise, doneCount, labelsFromHistory, lastPerformance, logSet, newSession,
  repeatFrom, suggestNext, summarizeSets, toPayload, updateSet,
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
