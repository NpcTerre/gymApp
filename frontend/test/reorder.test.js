import { describe, expect, it } from 'vitest';
import { dropIndex, shiftFor } from '../src/reorder.js';

// tres tarjetas de 60 px separadas 10 px
const slots = [{ top: 100, height: 60 }, { top: 170, height: 60 }, { top: 240, height: 60 }];

describe('arrastrar tarjetas', () => {
  it('cambia de posición al pasar de la mitad de la vecina', () => {
    expect(dropIndex(slots, 0, 0)).toBe(0);
    expect(dropIndex(slots, 0, 35)).toBe(0);
    expect(dropIndex(slots, 0, 45)).toBe(1);
    expect(dropIndex(slots, 0, 500)).toBe(2);
    expect(dropIndex(slots, 2, -45)).toBe(1);
    expect(dropIndex(slots, 2, -500)).toBe(0);
  });

  it('las tarjetas intermedias se apartan justo el hueco de la arrastrada', () => {
    expect([0, 1, 2].map((i) => shiftFor(slots, i, 0, 2))).toEqual([0, -70, -70]);
    expect([0, 1, 2].map((i) => shiftFor(slots, i, 2, 1))).toEqual([0, 70, 0]);
    expect([0, 1, 2].map((i) => shiftFor(slots, i, 1, 1))).toEqual([0, 0, 0]);
  });
});
