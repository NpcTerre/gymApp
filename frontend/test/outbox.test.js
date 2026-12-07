import { beforeEach, describe, expect, it } from 'vitest';
import { createOutbox } from '../src/outbox.js';

function fakeServer(statuses = []) {
  const calls = [];
  return {
    calls,
    send: async (op) => {
      calls.push(op);
      const s = statuses.length ? statuses.shift() : 200;
      if (s === 'offline') throw new TypeError('Failed to fetch');
      return { status: s };
    },
  };
}

beforeEach(() => localStorage.clear());

describe('outbox', () => {
  it('fusiona los PUT de la misma sesión: sólo se envía el último', async () => {
    const server = fakeServer();
    const box = createOutbox({ send: server.send });
    box.enqueue({ key: 'session:1', method: 'PUT', path: '/api/sessions/1', body: { v: 1 } });
    box.enqueue({ key: 'alias:x', method: 'POST', path: '/api/exercises/1/aliases', body: {} });
    box.enqueue({ key: 'session:1', method: 'PUT', path: '/api/sessions/1', body: { v: 2 } });
    await box.flush();
    expect(server.calls.map((c) => c.body.v ?? 'alias')).toEqual([2, 'alias']);
    expect(box.snapshot().pending).toBe(0);
  });

  it('sin red conserva todo y lo reintenta después', async () => {
    const server = fakeServer(['offline']);
    const box = createOutbox({ send: server.send });
    box.enqueue({ key: 'a', method: 'PUT', path: '/a', body: {} });
    box.enqueue({ key: 'b', method: 'PUT', path: '/b', body: {} });
    await box.flush();
    expect(box.snapshot().pending).toBe(2);
    await box.flush();
    expect(box.snapshot().pending).toBe(0);
  });

  it('sobrevive a recargar la página', async () => {
    createOutbox({ send: fakeServer(['offline']).send }).enqueue({ key: 'a', method: 'PUT', path: '/a', body: {} });
    const server = fakeServer();
    const reopened = createOutbox({ send: server.send });
    expect(reopened.snapshot().pending).toBe(1);
    await reopened.flush();
    expect(server.calls).toHaveLength(1);
  });

  it('un 400 no bloquea la cola: va a fallidos', async () => {
    const box = createOutbox({ send: fakeServer([400, 200]).send });
    box.enqueue({ key: 'a', method: 'PUT', path: '/a', body: {} });
    box.enqueue({ key: 'b', method: 'PUT', path: '/b', body: {} });
    await box.flush();
    expect(box.snapshot()).toMatchObject({ pending: 0 });
    expect(box.snapshot().failed.map((f) => [f.key, f.status])).toEqual([['a', 400]]);
  });

  it('un 500 para la cola para no desordenar', async () => {
    const server = fakeServer([500]);
    const box = createOutbox({ send: server.send });
    box.enqueue({ key: 'a', method: 'PUT', path: '/a', body: {} });
    box.enqueue({ key: 'b', method: 'PUT', path: '/b', body: {} });
    await box.flush();
    expect(server.calls).toHaveLength(1);
    expect(box.snapshot().pending).toBe(2);
  });

  it('si llega una versión nueva mientras se envía la anterior, no se pierde', async () => {
    let release;
    const calls = [];
    const box = createOutbox({
      send: (op) => {
        calls.push(op.body.v);
        return calls.length === 1 ? new Promise((r) => { release = () => r({ status: 200 }); }) : Promise.resolve({ status: 200 });
      },
    });
    box.enqueue({ key: 's', method: 'PUT', path: '/s', body: { v: 1 } });
    const first = box.flush();
    box.enqueue({ key: 's', method: 'PUT', path: '/s', body: { v: 2 } });
    release();
    await first;
    expect(calls).toEqual([1, 2]);
    expect(box.snapshot().pending).toBe(0);
  });

  it('un 401 (sesión caducada) no pierde nada: se para hasta volver a entrar', async () => {
    const server = fakeServer([401]);
    const box = createOutbox({ send: server.send });
    box.enqueue({ key: 'a', method: 'PUT', path: '/a', body: {} });
    box.enqueue({ key: 'b', method: 'PUT', path: '/b', body: {} });
    await box.flush();
    expect(server.calls).toHaveLength(1);
    expect(box.snapshot()).toMatchObject({ pending: 2, failed: [] });
    await box.flush(); // tras el login
    expect(box.snapshot().pending).toBe(0);
  });
});
