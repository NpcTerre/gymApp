import { render } from 'preact';
import { App } from './components/App.jsx';
import { Login } from './components/Login.jsx';
import { useAuth } from './session-auth.js';
import { load } from './storage.js';
import './styles.css';

function Root() {
  const auth = useAuth();
  if (auth.needsLogin) {
    const pending = load('outbox', { ops: [] }).ops.length;
    return <Login expired={auth.expired} pending={pending} onLoggedIn={auth.loggedIn} />;
  }
  return <App auth={auth} />;
}

render(<Root />, document.getElementById('app'));

// El service worker sólo en producción: en desarrollo cachearía el código de Vite
if ('serviceWorker' in navigator && import.meta.env.PROD) {
  window.addEventListener('load', () => navigator.serviceWorker.register('/sw.js'));
}
