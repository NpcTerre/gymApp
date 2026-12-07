import { describe, expect, it } from 'vitest';
import {
  DEFAULT_SETTINGS, buildMeasurement, changeOver, compositionHint, daysBetween, groupRelativeStrength,
  indicators, isEmptyMeasurement, latest, mergeMeasurements, reminders, weekStart, weeklyAverages, weightTrend,
} from '../src/body.js';

const m = (measuredOn, values = {}) => ({ measuredOn, ...values });

describe('fechas', () => {
  it('weekStart devuelve el lunes', () => {
    expect(weekStart('2026-12-07')).toBe('2026-12-07'); // lunes
    expect(weekStart('2026-12-13')).toBe('2026-12-07'); // domingo
    expect(weekStart('2026-12-14')).toBe('2026-12-14');
  });
  it('daysBetween cuenta días enteros aunque cambie la hora (horario de verano)', () => {
    expect(daysBetween('2026-03-28', '2026-03-30')).toBe(2);
    expect(daysBetween('2026-12-07', '2026-12-01')).toBe(-6);
  });
});

describe('weeklyAverages y weightTrend', () => {
  const data = [
    m('2026-11-02', { weightKg: 75 }), m('2026-11-04', { weightKg: 76 }),     // media 75,5
    m('2026-11-09', { weightKg: 75.8 }), m('2026-11-11', { waistCm: 80 }),    // 75,8 (la cintura no cuenta)
    m('2026-11-16', { weightKg: 76.1 }),
    m('2026-11-23', { weightKg: 76.4 }), m('2026-11-27', { weightKg: 76.4 }),
  ];

  it('agrupa por semana de lunes a domingo', () => {
    expect(weeklyAverages(data)).toEqual([
      { week: '2026-11-02', value: 75.5, weighIns: 2 },
      { week: '2026-11-09', value: 75.8, weighIns: 1 },
      { week: '2026-11-16', value: 76.1, weighIns: 1 },
      { week: '2026-11-23', value: 76.4, weighIns: 2 },
    ]);
  });

  it('la tendencia es la pendiente en kg por semana', () => {
    const t = weightTrend(weeklyAverages(data), 4);
    expect(t.perWeek).toBeCloseTo(0.3, 5);
    expect(t.pctPerWeek).toBeCloseTo(0.3 / 75.95 * 100, 5);
    expect(t.weeks).toBe(4);
  });

  it('salta semanas sin pesaje sin falsear la pendiente', () => {
    const t = weightTrend([{ week: '2026-11-02', value: 75 }, { week: '2026-11-23', value: 76.5 }]);
    expect(t.perWeek).toBeCloseTo(0.5, 5); // 1,5 kg en 3 semanas
  });

  it('con menos de dos semanas no hay tendencia', () => {
    expect(weightTrend([{ week: '2026-11-02', value: 75 }])).toBeNull();
  });
});

describe('reminders', () => {
  const settings = { ...DEFAULT_SETTINGS, weighEveryDays: 7, measureEveryDays: 14 };

  it('sin datos toca todo', () => {
    const r = reminders([], settings, '2026-12-07');
    expect(r.weigh.due).toBe(true);
    expect(r.measure.due).toBe(true);
  });

  it('cuenta desde el último pesaje y la última medida de cinta por separado', () => {
    const data = [m('2026-11-20', { weightKg: 76, waistCm: 81 }), m('2026-12-03', { weightKg: 76.2 })];
    const r = reminders(data, settings, '2026-12-07');
    expect(r.weigh).toMatchObject({ due: false, since: 4, inDays: 3 });
    expect(r.measure).toMatchObject({ due: true, since: 17 });
  });

  it('sólo cuentan las medidas que sigues', () => {
    const data = [m('2026-12-05', { weightKg: 76, calfCm: 38 })];
    const r = reminders(data, { ...settings, fields: ['weightKg', 'waistCm'] }, '2026-12-07');
    expect(r.measure.due).toBe(true);
  });

  it('si no sigues medidas de cinta no hay recordatorio de medirse', () => {
    const r = reminders([], { ...settings, fields: ['weightKg', 'heightCm'] }, '2026-12-07');
    expect(r.measure).toBeNull();
  });
});

describe('mergeMeasurements', () => {
  it('lo pendiente gana al servidor y lo borrado sin conexión desaparece', () => {
    const server = [m('2026-12-01', { weightKg: 76 }), m('2026-12-03', { weightKg: 77 })];
    const local = [m('2026-12-01', { weightKg: 75.5 }), { measuredOn: '2026-12-03', deleted: true }, m('2026-12-05', { weightKg: 76.2 })];
    const merged = mergeMeasurements(server, local, new Set(['body:2026-12-01', 'body:2026-12-03', 'body:2026-12-05']));
    expect(merged).toEqual([m('2026-12-01', { weightKg: 75.5 }), m('2026-12-05', { weightKg: 76.2 })]);
  });

  it('si ya se envió, manda el servidor', () => {
    const merged = mergeMeasurements([m('2026-12-01', { weightKg: 76 })], [m('2026-12-01', { weightKg: 75 })], new Set());
    expect(merged[0].weightKg).toBe(76);
  });
});

describe('buildMeasurement', () => {
  const existing = { measuredOn: '2026-12-07', weightKg: 76, waistCm: 81, notes: 'en ayunas' };

  it('al apuntar sólo el peso conserva el resto de medidas del día', () => {
    const out = buildMeasurement('2026-12-07', existing, { weightKg: 75.8 });
    expect(out).toMatchObject({ weightKg: 75.8, waistCm: 81, notes: 'en ayunas', armCm: null });
  });

  it('un campo vaciado se borra', () => {
    const out = buildMeasurement('2026-12-07', existing, { weightKg: 76, waistCm: null }, '');
    expect(out).toMatchObject({ waistCm: null, notes: null });
    expect(isEmptyMeasurement(buildMeasurement('2026-12-07', null, { weightKg: null }))).toBe(true);
  });
});

describe('indicadores', () => {
  it('IMC, cintura/altura y cintura/cadera con la última medida de cada cosa', () => {
    const data = [m('2026-10-01', { heightCm: 178 }), m('2026-12-01', { weightKg: 76, waistCm: 81, hipCm: 95 })];
    const byId = Object.fromEntries(indicators(data).map((i) => [i.id, i]));
    expect(byId.bmi.value).toBeCloseTo(76 / 1.78 ** 2, 5);
    expect(byId.bmi.note).toBe('normal');
    expect(byId.whtr.value).toBeCloseTo(81 / 178, 5);
    expect(byId.whtr.note).toMatch(/saludable/);
    expect(byId.whr.value).toBeCloseTo(81 / 95, 5);
  });

  it('sin altura no hay IMC', () => {
    expect(indicators([m('2026-12-01', { weightKg: 76 })])).toEqual([]);
  });

  it('latest ignora los días sin esa medida', () => {
    expect(latest([m('2026-12-01', { waistCm: 80 }), m('2026-12-05', { weightKg: 76 })], 'waistCm')).toEqual({ value: 80, day: '2026-12-01' });
  });
});

describe('compositionHint', () => {
  const up = { perWeek: 0.2, pctPerWeek: 0.26 };
  it('sube el peso y no la cintura: músculo', () => {
    expect(compositionHint(up, { delta: 0.3 })).toMatch(/ganas músculo/);
  });
  it('sube rápido peso y cintura: avisa', () => {
    expect(compositionHint({ perWeek: 0.6, pctPerWeek: 0.8 }, { delta: 1.5 })).toMatch(/recorta/);
  });
  it('bajan peso y cintura: grasa', () => {
    expect(compositionHint({ perWeek: -0.4, pctPerWeek: -0.5 }, { delta: -1 })).toMatch(/perdiendo grasa/);
  });
  it('estable', () => {
    expect(compositionHint({ perWeek: 0.05, pctPerWeek: 0.07 }, null)).toMatch(/mantenimiento/);
  });
});

describe('changeOver', () => {
  it('compara con la medida más reciente de hace al menos N días', () => {
    const data = [m('2026-10-01', { waistCm: 80 }), m('2026-11-05', { waistCm: 80.5 }), m('2026-11-20', { waistCm: 81 }), m('2026-12-05', { waistCm: 81.2 })];
    expect(changeOver(data, 'waistCm', 28, '2026-12-07')).toMatchObject({ delta: expect.closeTo(0.7, 5), from: '2026-11-05' });
  });
});

describe('groupRelativeStrength', () => {
  it('agrupa por ejercicio con el último ratio y su cambio', () => {
    const rows = [
      { exerciseId: 1, exerciseName: 'Press banca', weekStart: '2026-11-02', ratio: '1.00', e1rmKg: '76', bodyWeightKg: '76' },
      { exerciseId: 1, exerciseName: 'Press banca', weekStart: '2026-11-09', ratio: 1.05, e1rmKg: 80, bodyWeightKg: 76.2 },
      { exerciseId: 2, exerciseName: 'Sentadilla', weekStart: '2026-11-09', ratio: 1.5, e1rmKg: 114, bodyWeightKg: 76 },
    ];
    const [bench, squat] = groupRelativeStrength(rows);
    expect(bench.last.ratio).toBe(1.05);
    expect(bench.delta).toBeCloseTo(0.05, 5);
    expect(squat.delta).toBeNull();
  });
});
