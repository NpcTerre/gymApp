import { useEffect, useState } from 'preact/hooks';
import { authInfo, login } from '../api.js';

/**
 * Pantalla de entrada. Si la sesión caducó, lo apuntado sigue guardado en el
 * móvil y se envía en cuanto vuelvas a entrar.
 */
export function Login({ expired, pending, onLoggedIn }) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [demo, setDemo] = useState(null);
  const [busy, setBusy] = useState(false);
  const [slow, setSlow] = useState(false);
  const [error, setError] = useState(null);
  const [online, setOnline] = useState(() => navigator.onLine);

  useEffect(() => {
    authInfo().then((info) => {
      if (info.demo) {
        setDemo(info);
        setUsername(info.demoUsername);
        setPassword(info.demoPassword);
      }
    }).catch(() => {});
    const on = () => setOnline(true);
    const off = () => setOnline(false);
    window.addEventListener('online', on);
    window.addEventListener('offline', off);
    return () => { window.removeEventListener('online', on); window.removeEventListener('offline', off); };
  }, []);

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    // En el plan gratuito el servidor se duerme: la primera petición puede tardar ~1 min
    const t = setTimeout(() => setSlow(true), 4000);
    try {
      onLoggedIn(await login(username.trim(), password));
    } catch (err) {
      setError(err.status ? err.message : 'No se puede conectar con el servidor. ¿Hay conexión?');
    } finally {
      clearTimeout(t);
      setBusy(false);
      setSlow(false);
    }
  }

  return (
    <div class="login">
      <form class="card login-card" onSubmit={submit}>
        <h1>gymApp</h1>
        {expired && (
          <p class="warn">
            Tu sesión ha caducado. {pending > 0
              ? `Tienes ${pending} cambio${pending === 1 ? '' : 's'} guardado${pending === 1 ? '' : 's'} en el móvil: se enviarán al entrar.`
              : 'Lo que apuntaste sigue guardado en el móvil.'}
          </p>
        )}
        {demo && (
          <p class="hint">
            Demo pública con datos ficticios. Entra con usuario <code>{demo.demoUsername}</code> y
            contraseña <code>{demo.demoPassword}</code>; los cambios se borran cada cierto tiempo.
          </p>
        )}
        <label>
          Usuario
          <input type="text" name="username" autocomplete="username" autocapitalize="none" spellcheck={false}
            required value={username} onInput={(e) => setUsername(e.currentTarget.value)} />
        </label>
        <label>
          Contraseña
          <input type="password" name="password" autocomplete="current-password" required
            value={password} onInput={(e) => setPassword(e.currentTarget.value)} />
        </label>
        {error && <p class="error" role="alert">{error}</p>}
        {!online && <p class="warn">Sin conexión: para entrar hace falta red (sólo la primera vez).</p>}
        <button type="submit" class="primary big" disabled={busy || !online}>
          {busy ? 'Entrando…' : 'Entrar'}
        </button>
        {slow && <p class="hint">El servidor estaba dormido y está arrancando. Puede tardar hasta un minuto.</p>}
      </form>
    </div>
  );
}
