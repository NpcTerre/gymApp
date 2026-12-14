import { describe, expect, it } from 'vitest';
import {
  IGNORE, initialDecisions, localDate, mergeDecisions, pendingCount, summarize, toRequest,
} from '../src/import-notes.js';

const names = [
  { key: '|press plano', text: 'press plano', exerciseId: 1, suggestions: [{ exerciseId: 1, name: 'Press banca con barra', score: 1 }] },
  { key: '|cosa rara', text: 'cosa rara', exerciseId: null, suggestions: [{ exerciseId: 7, name: 'Remo', score: 0.4 }] },
];

const preview = {
  sessions: [
    { date: '2026-03-14', exercises: [
      { key: '|press plano', sets: [{}, {}] },
      { key: '|cosa rara', sets: [{}] },
    ] },
    { date: '2026-03-15', exercises: [{ key: '|cosa rara', sets: [{}, {}, {}] }] },
  ],
};

describe('importar notas', () => {
  it('las coincidencias exactas vienen decididas y el resto queda pendiente', () => {
    const d = initialDecisions(names);
    expect(d['|press plano']).toEqual({ exerciseId: 1, name: 'Press banca con barra' });
    expect(d['|cosa rara']).toBeNull();
    expect(pendingCount(d)).toBe(1);
  });

  it('al volver a analizar se conserva lo decidido', () => {
    const d = mergeDecisions(names, { '|cosa rara': IGNORE, '|otra': { exerciseId: 3 } });
    expect(d['|cosa rara']).toEqual(IGNORE);
    expect(d['|otra']).toBeUndefined();
  });

  it('resume lo que se importa y manda sólo lo decidido', () => {
    const d = initialDecisions(names);
    expect(summarize(preview, d)).toEqual({ sessions: 1, sets: 2, skipped: 2, first: '2026-03-14', last: '2026-03-14' });
    d['|cosa rara'] = { exerciseId: 7, name: 'Remo' };
    expect(summarize(preview, d)).toMatchObject({ sessions: 2, sets: 6, skipped: 0, last: '2026-03-15' });
    d['|press plano'] = IGNORE;
    expect(toRequest(d)).toEqual([{ key: '|press plano', ignore: true }, { key: '|cosa rara', exerciseId: 7 }]);
  });

  it('las fechas sin hora no se desplazan por la zona horaria', () => {
    expect(localDate('2026-03-14').getDate()).toBe(14);
  });
});
