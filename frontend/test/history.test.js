import { describe, expect, it, vi } from 'vitest';

vi.mock('preact/hooks', () => ({}));
const { mergeHistory, pendingDeletes } = await import('../src/app-state.js');

const s = (id, startedAt, sets = 1) => ({
  id, startedAt, exercises: [{ id: `e-${id}`, exerciseId: 1, sets: Array(sets).fill({ weightKg: 50, reps: 5 }) }],
});

describe('mergeHistory', () => {
  it('lo pendiente de enviar gana a la versión del servidor', () => {
    const merged = mergeHistory([s('a', '2026-12-01', 3)], [s('a', '2026-12-01', 8)], new Set(['session:a']));
    expect(merged[0].exercises[0].sets).toHaveLength(8);
  });

  it('si ya se envió, manda el servidor', () => {
    const merged = mergeHistory([s('a', '2026-12-01', 8)], [s('a', '2026-12-01', 3)], new Set());
    expect(merged[0].exercises[0].sets).toHaveLength(8);
  });

  it('con dos versiones locales de la misma sesión, gana la primera (la recién terminada)', () => {
    const merged = mergeHistory([], [s('a', '2026-12-01', 8), s('a', '2026-12-01', 3)], new Set(['session:a']));
    expect(merged).toHaveLength(1);
    expect(merged[0].exercises[0].sets).toHaveLength(8);
  });

  it('ordena de más reciente a más antigua y quita sesiones vacías', () => {
    const empty = { id: 'z', startedAt: '2026-12-09', exercises: [] };
    const merged = mergeHistory([s('a', '2026-12-01'), empty], [s('b', '2026-12-05')], new Set());
    expect(merged.map((x) => x.id)).toEqual(['b', 'a']);
  });
});

describe('borrar entrenamientos', () => {
  it('una sesión con el borrado pendiente no vuelve aunque el servidor aún la tenga', () => {
    const ops = [{ key: 'session:a', method: 'DELETE', path: '/api/sessions/a' }];
    const merged = mergeHistory([s('a', '2026-12-01'), s('b', '2026-12-02')], [s('a', '2026-12-01')],
      new Set(['session:a']), pendingDeletes(ops));
    expect(merged.map((x) => x.id)).toEqual(['b']);
  });

  it('sólo cuenta como borrado un DELETE de sesión', () => {
    const ops = [
      { key: 'session:a', method: 'PUT', path: '/api/sessions/a' },
      { key: 'session:b', method: 'DELETE', path: '/api/sessions/b' },
      { key: 'body:2026-12-01', method: 'DELETE', path: '/api/body/measurements/2026-12-01' },
    ];
    expect([...pendingDeletes(ops)]).toEqual(['b']);
  });
});
