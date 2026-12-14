import { useState } from 'preact/hooks';
import { formatDay, formatDuration } from '../format.js';
import { effectiveCount, sessionSeconds, summarizeSets } from '../session.js';
import { Account } from './Account.jsx';
import { ImportNotes } from './ImportNotes.jsx';

export function History({ app, auth }) {
  const pending = new Set(app.sync.ops?.map((o) => o.key) ?? []);
  const sessions = app.history.filter((s) => s.id !== app.draft?.id);

  return (
    <div class="history">
      {app.sync.failed.length > 0 && (
        <section class="card failed">
          <h3>⚠ Cambios que el servidor ha rechazado</h3>
          <ul>
            {app.sync.failed.map((f) => (
              <li key={f.seq}><code>{f.method} {f.path}</code> → {f.status}</li>
            ))}
          </ul>
          <button type="button" onClick={app.dismissFailed}>Entendido</button>
        </section>
      )}
      {!sessions.length && (app.loading
        ? <p class="empty">Cargando tus sesiones… <br /><small>Si el servidor estaba dormido, puede tardar hasta un minuto.</small></p>
        : <p class="empty">Todavía no hay sesiones.</p>)}
      <ul class="cards">
        {sessions.map((s) => (
          <li class="card" key={s.id}>
            <details>
              <summary>
                <strong>{formatDay(s.startedAt)}</strong> {s.label && <span class="tag">{s.label}</span>}
                {pending.has(`session:${s.id}`) && <span class="badge badge-pending">pendiente</span>}
                <small> · {effectiveCount(s)} series{sessionSeconds(s) != null && ` · ⏱ ${formatDuration(sessionSeconds(s))}`}</small>
              </summary>
              <ul class="history-exercises">
                {s.exercises.map((e) => (
                  <li key={e.id}><strong>{e.exerciseName}</strong> <span>{summarizeSets(e.sets)}</span></li>
                ))}
              </ul>
              {s.sessionRpe && <p class="hint">RPE de la sesión: {s.sessionRpe}</p>}
              {s.notes && <p class="hint">{s.notes}</p>}
              <DeleteSession session={s} onDelete={app.deleteSession} />
            </details>
          </li>
        ))}
      </ul>
      <button type="button" class="link" onClick={app.refresh} disabled={app.loading}>
        {app.loading ? 'Actualizando…' : 'Actualizar'}
      </button>
      {auth && !auth.user?.demo && <ImportNotes app={app} />}
      {auth && <Account user={auth.user} />}
      {auth && <Logout auth={auth} pending={app.sync.pending} />}
    </div>
  );
}

/** Borrar un entrenamiento entero: el primer toque pide confirmación, el segundo lo borra. */
function DeleteSession({ session, onDelete }) {
  const [confirming, setConfirming] = useState(false);
  if (!confirming) {
    return (
      <div class="history-delete">
        <button type="button" class="danger small" onClick={() => setConfirming(true)}>Borrar entrenamiento</button>
      </div>
    );
  }
  return (
    <div class="history-delete">
      <p class="warn">
        Se borrará el entrenamiento del {formatDay(session.startedAt)} con todas sus series. No se puede deshacer.
      </p>
      <button type="button" class="danger small" onClick={() => onDelete(session.id)}>Sí, borrarlo</button>
      <button type="button" class="small" onClick={() => setConfirming(false)}>Cancelar</button>
    </div>
  );
}

/** Cerrar sesión borra los datos del móvil. Si queda algo sin enviar, pide confirmar con un segundo toque. */
function Logout({ auth, pending }) {
  const [confirming, setConfirming] = useState(false);
  return (
    <section class="logout">
      {auth.user?.username && <p class="hint">Sesión iniciada como <strong>{auth.user.username}</strong>.</p>}
      {confirming && pending > 0 && (
        <p class="warn">Hay {pending} cambio{pending === 1 ? '' : 's'} sin enviar que se perderán. ¿Cerrar sesión igualmente?</p>
      )}
      <button
        type="button"
        class="danger small"
        onClick={() => (pending > 0 && !confirming ? setConfirming(true) : auth.logout())}
      >
        {confirming && pending > 0 ? 'Sí, cerrar sesión' : 'Cerrar sesión'}
      </button>
    </section>
  );
}
