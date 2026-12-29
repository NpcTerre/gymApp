import { describe, expect, it } from 'vitest';
import {
  actionOf, applySuggestion, currentGym, epley, lastActiveWeek, newRecords, suggestionFor, suggestionText, volumeRows, volumeStatus,
  volumeSummary,
} from '../src/insights.js';
import { repeatFrom } from '../src/session.js';

const sets = (...list) => list.map(([weightKg, reps, setType = 'efectiva']) => ({ setType, weightKg, reps }));

const subir = {
  exerciseId: 1, action: 'SUBIR', weightKg: 62.5, previousWeightKg: 60, repsTarget: 6, repMin: 6, repMax: 10,
  incrementKg: 2.5, loadType: 'externa', basedOnStartedAt: '2026-12-01T17:00:00Z',
};

describe('volumen por músculo', () => {
  it('clasifica frente al rango objetivo', () => {
    expect(volumeStatus(0, 10, 20)).toBe('nada');
    expect(volumeStatus(6, 10, 20)).toBe('bajo');
    expect(volumeStatus(10, 10, 20)).toBe('ok');
    expect(volumeStatus(20.5, 10, 20)).toBe('alto');
  });

  const data = {
    weeks: ['2026-11-16', '2026-11-23', '2026-11-30', '2026-12-07'],
    muscles: [
      { muscleCode: 'pecho', muscleName: 'Pecho', bodyRegion: 'tren_superior', minSets: 10, maxSets: 20, customTarget: false, effectiveSets: [12, 8, 10, 0], directSets: [12, 8, 10, 0] },
      { muscleCode: 'triceps', muscleName: 'Tríceps', bodyRegion: 'tren_superior', minSets: 10, maxSets: 20, customTarget: false, effectiveSets: [6, 4, 5, 0], directSets: [0, 0, 0, 0] },
      { muscleCode: 'gemelos', muscleName: 'Gemelos', bodyRegion: 'tren_inferior', minSets: 6, maxSets: 10, customTarget: true, effectiveSets: [0, 0, 0, 0], directSets: [0, 0, 0, 0] },
    ],
  };

  it('ordena por series, con los músculos sin series al final', () => {
    const rows = volumeRows(data, 2);
    expect(rows.map((r) => r.code)).toEqual(['pecho', 'triceps', 'gemelos']);
    expect(rows[0]).toMatchObject({ sets: 10, status: 'ok' });
    expect(rows[1].status).toBe('bajo');
    expect(rows[2]).toMatchObject({ status: 'nada', custom: true });
    expect(volumeSummary(rows)).toBe('1 en objetivo · 1 por debajo · 1 sin series');
  });

  it('calcula la media de varias semanas sin salirse del principio', () => {
    expect(volumeRows(data, 2, 3)[0].sets).toBe(10);
    expect(volumeRows(data, 0, 4)[0].sets).toBe(12);
  });

  it('abre el panel en la última semana con series', () => {
    expect(lastActiveWeek(data)).toBe(2);
    expect(lastActiveWeek(null)).toBe(0);
  });
});

describe('sugerencias de carga', () => {
  it('descarta la sugerencia si hay una sesión más nueva sin sincronizar', () => {
    const newer = { startedAt: '2026-12-05T17:00:00Z', exercises: [{ exerciseId: 1, sets: sets([60, 10]) }] };
    const older = { startedAt: '2026-11-20T17:00:00Z', exercises: [{ exerciseId: 1, sets: sets([60, 10]) }] };
    expect(suggestionFor([subir], 1, [older])).toBe(subir);
    expect(suggestionFor([subir], 1, [newer, older])).toBeNull();
    expect(suggestionFor([subir], 2, [])).toBeNull();
  });

  it('texto corto', () => {
    expect(suggestionText(subir)).toBe('↑ 62,5 kg × 6');
    expect(suggestionText({ ...subir, action: 'RETOMAR', weightKg: 0, loadType: 'corporal_lastre', repsTarget: 6 }))
      .toBe('↺ sin lastre × 6');
  });

  it('al subir, las series de trabajo pasan al peso nuevo y al mínimo del rango', () => {
    const plan = applySuggestion(sets([40, 10, 'calentamiento'], [60, 10], [60, 10], [60, 11]), subir);
    expect(plan.map((s) => [s.weightKg, s.reps])).toEqual([[40, 10], [62.5, 6], [62.5, 6], [62.5, 6]]);
  });

  it('en una pirámide mueve todas las series lo mismo', () => {
    const s = { ...subir, weightKg: 52.5, previousWeightKg: 50 };
    const plan = applySuggestion(sets([40, 10], [50, 10], [45, 8]), s);
    expect(plan.map((x) => x.weightKg)).toEqual([42.5, 52.5, 47.5]);
  });

  it('al mantener pide una repetición más en las series de trabajo', () => {
    const s = { ...subir, action: 'MANTENER', weightKg: 60, repsTarget: 9 };
    const plan = applySuggestion(sets([60, 9], [60, 8], [60, 8]), s);
    expect(plan.map((x) => x.reps)).toEqual([9, 9, 9]);
  });

  it('al retomar baja también calentamientos y series ligeras, redondeando hacia abajo', () => {
    const s = { ...subir, action: 'RETOMAR', weightKg: 60, previousWeightKg: 100, repsTarget: 6 };
    const plan = applySuggestion(sets([50, 10, 'calentamiento'], [100, 5], [90, 12]), s);
    expect(plan.map((x) => [x.weightKg, x.reps])).toEqual([[30, 10], [60, 6], [52.5, 12]]);
  });

  it('repetir sesión aplica el ajuste a cada ejercicio', () => {
    const previous = {
      label: 'Empuje',
      startedAt: '2026-12-01T17:00:00Z',
      exercises: [{ exerciseId: 1, exerciseName: 'Press banca', sets: sets([60, 10], [60, 10]) }],
    };
    const draft = repeatFrom(previous, new Date(), (id, list) => applySuggestion(list, suggestionFor([subir], id, [])));
    expect(draft.exercises[0].sets.map((x) => [x.weightKg, x.reps, x.done])).toEqual([[62.5, 6, false], [62.5, 6, false]]);
  });
});

describe('récords', () => {
  it('1RM estimado de Epley como en el servidor', () => {
    expect(epley(60, 10)).toBe(80);
    expect(epley(100, 1)).toBe(100);
    expect(epley(40, 15)).toBeNull();
  });

  it('detecta récord de 1RM y de peso sólo con carga externa', () => {
    const record = { loadType: 'externa', bestE1rmKg: 80, maxWeightKg: 65 };
    const done = (w, r) => ({ setType: 'efectiva', weightKg: w, reps: r, done: true });
    expect(newRecords([done(62.5, 10)], record).map((r) => r.kind)).toEqual(['e1rm']);
    expect(newRecords([done(67.5, 3)], record).map((r) => r.kind)).toEqual(['peso']);
    expect(newRecords([done(60, 8)], record)).toEqual([]);
    expect(newRecords([{ ...done(90, 10), done: false }], record)).toEqual([]);
    expect(newRecords([done(30, 10)], { ...record, loadType: 'corporal_lastre' })).toEqual([]);
  });
});

describe('ejercicios asistidos (menos peso es mejor)', () => {
  const asistido = { ...subir, loadType: 'corporal_asistida', weightKg: 15, previousWeightKg: 20, incrementKg: 5 };

  it('progresar es quitar asistencia, y así se dice', () => {
    expect(suggestionText(asistido)).toBe('↓ 15 kg de asistencia × 6');
    expect(suggestionText({ ...asistido, weightKg: 0 })).toBe('↓ sin asistencia × 6');
    expect(actionOf(asistido)).toMatchObject({ label: 'Menos asistencia', cls: 'up' });
    expect(actionOf({ ...asistido, action: 'BAJAR' })).toMatchObject({ icon: '↑', label: 'Más asistencia', cls: 'down' });
    expect(applySuggestion(sets([20, 10], [30, 10]), asistido).map((s) => s.weightKg)).toEqual([15, 30]);
  });

  it('el récord es la serie con menos asistencia, sin contar calentamientos', () => {
    const record = { loadType: 'corporal_asistida', bestE1rmKg: null, maxWeightKg: 20 };
    const done = (w, setType = 'efectiva') => ({ setType, weightKg: w, reps: 8, done: true });
    expect(newRecords([done(25), done(15)], record)).toEqual([{ kind: 'asistencia', value: 15 }]);
    expect(newRecords([done(0)], record)).toEqual([{ kind: 'asistencia', value: 0 }]);
    expect(newRecords([done(30)], record)).toEqual([]);
    expect(newRecords([done(20)], record)).toEqual([]);
    expect(newRecords([done(10, 'calentamiento')], record)).toEqual([]);
    expect(newRecords([], record)).toEqual([]);
  });
});

describe('currentGym', () => {
  it('devuelve el gimnasio marcado como actual o null', () => {
    expect(currentGym(null)).toBeNull();
    expect(currentGym({ gyms: [{ id: null, name: null, current: false }] })).toBeNull();
    expect(currentGym({ gyms: [{ id: 1, name: 'Anterior', current: false }, { id: 2, name: 'Fitness Park', current: true }] }).name)
      .toBe('Fitness Park');
  });
});
