import { describe, expect, it } from 'vitest';
import { normalize, searchCatalog } from '../src/search.js';

const catalog = [
  { exerciseId: 1, name: 'Press banca con barra', aliases: ['press plano libre', 'banca', 'bench'] },
  { exerciseId: 2, name: 'Press banca con mancuernas', aliases: ['press plano mancuernas'] },
  { exerciseId: 3, name: 'Jalón al pecho', aliases: ['jalon', 'polea al pecho'] },
  { exerciseId: 4, name: 'Sentadilla trasera con barra', aliases: ['sentadilla', 'squat'] },
];

describe('normalize', () => {
  it('quita tildes, mayúsculas y signos', () => {
    expect(normalize('  Jalón  al PECHO! ')).toBe('jalon al pecho');
  });
});

describe('searchCatalog', () => {
  it('encuentra por alias aunque cambie la forma de escribirlo', () => {
    expect(searchCatalog(catalog, 'Press Plano Libre')[0].exerciseId).toBe(1);
    expect(searchCatalog(catalog, 'jalon')[0].exerciseId).toBe(3);
  });

  it('acepta palabras sueltas como prefijos', () => {
    const r = searchCatalog(catalog, 'pres manc');
    expect(r.map((x) => x.exerciseId)).toEqual([2]);
  });

  it('pone primero la coincidencia exacta y luego lo usado recientemente', () => {
    expect(searchCatalog(catalog, 'banca')[0].exerciseId).toBe(1);
    const r = searchCatalog(catalog, 'press', { recentIds: [2] });
    expect(r[0].exerciseId).toBe(2);
  });

  it('sin texto no devuelve nada', () => {
    expect(searchCatalog(catalog, '  ')).toEqual([]);
  });
});
