import { useEffect, useState } from 'preact/hooks';
import { changePassword, createUser, listUsers, resetUserPassword } from '../api.js';

/**
 * Ajustes de la cuenta, al final del historial. El propietario puede crear
 * cuentas para otras personas (cada una ve sólo sus datos); el resto puede
 * cambiar su contraseña.
 */
export function Account({ user }) {
  if (!user || user.demo) return null;
  return user.admin ? <Accounts /> : <ChangePassword />;
}

function useSubmit() {
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);
  async function run(fn, ok) {
    setBusy(true);
    setMsg(null);
    try {
      await fn();
      setMsg({ ok: true, text: ok });
    } catch (err) {
      setMsg({ ok: false, text: err.status ? err.message : 'No se puede conectar con el servidor. ¿Hay conexión?' });
    } finally {
      setBusy(false);
    }
  }
  const feedback = msg && <p class={msg.ok ? 'hint' : 'error'} role={msg.ok ? 'status' : 'alert'}>{msg.text}</p>;
  return { busy, run, feedback };
}

function ChangePassword() {
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const { busy, run, feedback } = useSubmit();

  function submit(e) {
    e.preventDefault();
    run(async () => {
      await changePassword(current, next);
      setCurrent('');
      setNext('');
    }, 'Contraseña cambiada.');
  }

  return (
    <details class="card account">
      <summary>Cambiar contraseña</summary>
      <form onSubmit={submit}>
        <label>
          Contraseña actual
          <input type="password" autocomplete="current-password" required
            value={current} onInput={(e) => setCurrent(e.currentTarget.value)} />
        </label>
        <label>
          Contraseña nueva (mín. 8 caracteres)
          <input type="password" autocomplete="new-password" required minLength={8}
            value={next} onInput={(e) => setNext(e.currentTarget.value)} />
        </label>
        {feedback}
        <button type="submit" class="primary" disabled={busy}>{busy ? 'Guardando…' : 'Cambiar'}</button>
      </form>
    </details>
  );
}

function Accounts() {
  const [open, setOpen] = useState(false);
  const [users, setUsers] = useState(null);
  const [username, setUsername] = useState('');
  const [name, setName] = useState('');
  const [password, setPassword] = useState('');
  const [resetting, setResetting] = useState(null);
  const [newPassword, setNewPassword] = useState('');
  const { busy, run, feedback } = useSubmit();

  useEffect(() => {
    if (open && users == null) listUsers().then(setUsers).catch(() => setUsers([]));
  }, [open]);

  function create(e) {
    e.preventDefault();
    const u = username.trim().toLowerCase();
    run(async () => {
      const created = await createUser(u, name.trim(), password);
      setUsers((list) => [...(list ?? []), created]);
      setUsername('');
      setName('');
      setPassword('');
    }, `Cuenta creada. Pásale el usuario «${u}» y la contraseña; podrá cambiarla desde Historial.`);
  }

  function reset(e) {
    e.preventDefault();
    run(async () => {
      await resetUserPassword(resetting.id, newPassword);
      setResetting(null);
      setNewPassword('');
    }, `Contraseña de «${resetting.username}» cambiada.`);
  }

  return (
    <details class="card account" onToggle={(e) => setOpen(e.currentTarget.open)}>
      <summary>Cuentas de otras personas</summary>
      <p class="hint">Cada cuenta entra con su usuario y contraseña y sólo ve sus propios entrenos y medidas.</p>
      {users?.length > 0 && (
        <ul class="account-list">
          {users.map((u) => (
            <li key={u.id}>
              <span><strong>{u.username}</strong>{u.displayName !== u.username && <small> · {u.displayName}</small>}</span>
              <button type="button" class="link inline" onClick={() => { setResetting(u); setNewPassword(''); }}>
                Nueva contraseña
              </button>
            </li>
          ))}
        </ul>
      )}
      {resetting ? (
        <form onSubmit={reset}>
          <label>
            Contraseña nueva para «{resetting.username}» (mín. 8)
            <input type="password" autocomplete="new-password" required minLength={8}
              value={newPassword} onInput={(e) => setNewPassword(e.currentTarget.value)} />
          </label>
          {feedback}
          <div class="row">
            <button type="submit" class="primary" disabled={busy}>Guardar</button>
            <button type="button" onClick={() => setResetting(null)}>Cancelar</button>
          </div>
        </form>
      ) : (
        <form onSubmit={create}>
          <label>
            Usuario
            <input type="text" autocomplete="off" autocapitalize="none" spellcheck={false} required
              minLength={3} maxLength={30} pattern="[A-Za-z0-9._\-]{3,30}"
              title="De 3 a 30 caracteres: letras sin tilde, números, punto, guion o guion bajo"
              value={username} onInput={(e) => setUsername(e.currentTarget.value)} />
          </label>
          <label>
            Nombre (opcional)
            <input type="text" maxLength={60} value={name} onInput={(e) => setName(e.currentTarget.value)} />
          </label>
          <label>
            Contraseña (mín. 8 caracteres)
            <input type="password" autocomplete="new-password" required minLength={8}
              value={password} onInput={(e) => setPassword(e.currentTarget.value)} />
          </label>
          {feedback}
          <button type="submit" class="primary" disabled={busy}>{busy ? 'Creando…' : 'Crear cuenta'}</button>
        </form>
      )}
    </details>
  );
}
