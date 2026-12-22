import { useEffect, useState } from 'preact/hooks';
import { formatDuration } from '../format.js';
import { effectiveCount, lastPerformedAt } from '../session.js';

function useNow(intervalMs = 1000) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), intervalMs);
    return () => clearInterval(t);
  }, [intervalMs]);
  return now;
}

/**
 * Tiempo de entreno y de descanso, siempre a la vista en la cabecera mientras
 * hay una sesión en curso (en cualquier pestaña y con un panel abierto).
 * El reloj vive aquí para que cada segundo sólo se repinte esta barra.
 */
export function SessionBar({ draft }) {
  const now = useNow();
  const since = (iso) => formatDuration((now - Date.parse(iso)) / 1000);
  const lastSet = lastPerformedAt(draft);

  return (
    <dl class="session-bar">
      <div>
        <dt>Entreno</dt>
        <dd>{since(draft.startedAt)}</dd>
      </div>
      <div class="rest">
        <dt>Descanso</dt>
        <dd>{lastSet ? since(lastSet) : '–'}</dd>
      </div>
      <div>
        <dt>Series</dt>
        <dd>{effectiveCount(draft)}</dd>
      </div>
    </dl>
  );
}
