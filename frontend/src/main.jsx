import { render } from 'preact';
import { App } from './components/App.jsx';
import './styles.css';

render(<App />, document.getElementById('app'));

// El service worker sólo en producción: en desarrollo cachearía el código de Vite
if ('serviceWorker' in navigator && import.meta.env.PROD) {
  window.addEventListener('load', () => navigator.serviceWorker.register('/sw.js'));
}
