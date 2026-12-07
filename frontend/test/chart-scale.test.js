import { describe, expect, it } from 'vitest';
import { linear, nearestIndex, niceTicks } from '../src/chart-scale.js';

describe('escalas del gráfico', () => {
  it('marcas redondas que cubren los datos', () => {
    expect(niceTicks(33.2, 45.9)).toEqual([30, 35, 40, 45, 50]);
    const flat = niceTicks(60, 60);
    expect(flat[0]).toBeLessThan(60);
    expect(flat[flat.length - 1]).toBeGreaterThan(60);
  });

  it('escala lineal y punto más cercano', () => {
    const x = linear([0, 10], [0, 100]);
    expect(x(5)).toBe(50);
    expect(nearestIndex([0, 40, 100], 65)).toBe(1);
  });
});
