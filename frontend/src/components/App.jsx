import { useEffect, useState } from 'preact/hooks';
import { useAppState } from '../app-state.js';
import { useInsights } from '../insights-state.js';
import { useBody } from '../body-state.js';
import { Body } from './Body.jsx';
import { History } from './History.jsx';
import { Progress } from './Progress.jsx';
import { Workout } from './Workout.jsx';

const TABS = [
  { id: 'entreno', label: 'Entreno', icon: '🏋️' },
  { id: 'progreso', label: 'Progreso', icon: '📈' },
  { id: 'cuerpo', label: 'Cuerpo', icon: '📏' },
  { id: 'historial', label: 'Historial', icon: '🗓️' },
];

function currentTab() {
  const id = location.hash.replace('#', '');
  return TABS.some((t) => t.id === id) ? id : 'entreno';
}

function SyncBadge({ online, sync, loading }) {
  if (sync.failed.length) return <span class="badge badge-error">⚠ {sync.failed.length} con error</span>;
  if (!online) return <span class="badge badge-offline">Sin conexión{sync.pending ? ` · ${sync.pending} pendientes` : ''}</span>;
  if (sync.pending) return <span class="badge badge-pending">Sincronizando {sync.pending}…</span>;
  if (loading) return <span class="badge badge-pending">Cargando…</span>;
  return <span class="badge badge-ok">✓ Guardado</span>;
}

export function App({ auth }) {
  const app = useAppState();
  const insights = useInsights(app);
  const body = useBody(app);
  const [tab, setTab] = useState(currentTab);

  useEffect(() => {
    const onHash = () => setTab(currentTab());
    window.addEventListener('hashchange', onHash);
    return () => window.removeEventListener('hashchange', onHash);
  }, []);

  return (
    <div class="app">
      <header class="topbar">
        <h1>gymApp{auth?.user?.demo && <span class="tag tag-demo">demo</span>}</h1>
        <SyncBadge online={app.online} sync={app.sync} loading={app.loading} />
      </header>
      <main>
        {tab === 'entreno' && <Workout app={app} insights={insights} />}
        {tab === 'progreso' && <Progress app={app} insights={insights} />}
        {tab === 'cuerpo' && <Body body={body} app={app} />}
        {tab === 'historial' && <History app={app} auth={auth} />}
      </main>
      <nav class="tabbar">
        {TABS.map((t) => (
          <a key={t.id} href={`#${t.id}`} class={tab === t.id ? 'active' : ''} aria-current={tab === t.id ? 'page' : undefined}>
            <span aria-hidden="true">{t.icon}</span>
            {t.label}
            {t.id === 'cuerpo' && body.anyDue && <i class="tab-dot" aria-label="(toca medirse)" />}
          </a>
        ))}
      </nav>
    </div>
  );
}
