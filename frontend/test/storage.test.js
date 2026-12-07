import { beforeEach, describe, expect, it } from 'vitest';
import { clearAll, load, save } from '../src/storage.js';

beforeEach(() => localStorage.clear());

describe('storage', () => {
  it('clearAll borra sólo lo de la app', () => {
    save('history', [1]);
    save('outbox', { ops: [] });
    localStorage.setItem('otra-cosa', 'x');
    clearAll();
    expect(load('history', null)).toBeNull();
    expect(load('outbox', null)).toBeNull();
    expect(localStorage.getItem('otra-cosa')).toBe('x');
  });
});
