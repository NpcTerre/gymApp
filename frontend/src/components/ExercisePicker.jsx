import { useEffect, useMemo, useState } from 'preact/hooks';
import { apiGet } from '../api.js';
import { normalize, searchCatalog } from '../search.js';
import { recentExercises } from '../session.js';
import { Sheet } from './Sheet.jsx';

/**
 * Buscador de ejercicios. No se escribe el nombre: se elige.
 * 1. Sin texto: los usados recientemente.
 * 2. Con texto: búsqueda local en el catálogo (sin red, instantánea).
 * 3. Si no hay nada y hay conexión: búsqueda difusa en el servidor (erratas).
 *    Elegir uno de esos resultados guarda lo escrito como alias.
 */
export function ExercisePicker({ app, title = 'Añadir ejercicio', onPick, onClose, children }) {
  const [query, setQuery] = useState('');
  const [remote, setRemote] = useState([]);

  const recent = useMemo(() => {
    const byId = new Map(app.catalog.map((e) => [e.exerciseId, e]));
    return recentExercises(app.history).map((r) => byId.get(r.exerciseId) ?? r).slice(0, 12);
  }, [app.catalog, app.history]);

  const local = useMemo(
    () => searchCatalog(app.catalog, query, { limit: 12, recentIds: recent.map((r) => r.exerciseId) }),
    [app.catalog, query, recent],
  );

  useEffect(() => {
    setRemote([]);
    if (!query.trim() || local.length || !app.online) return undefined;
    const t = setTimeout(() => {
      apiGet(`/api/exercises?q=${encodeURIComponent(query)}&limit=6`).then(setRemote).catch(() => {});
    }, 250);
    return () => clearTimeout(t);
  }, [query, local.length, app.online]);

  const pick = (exercise, fuzzy) => {
    if (fuzzy && normalize(query) !== normalize(exercise.name)) app.learnAlias(exercise.exerciseId, query);
    onPick(exercise);
  };

  const items = query.trim() ? local : recent;

  return (
    <Sheet title={title} onClose={onClose}>
      {children}
      <input
        class="search"
        type="search"
        aria-label="Buscar ejercicio"
        placeholder="press plano, jalón, sentadilla…"
        value={query}
        autoFocus
        onInput={(e) => setQuery(e.currentTarget.value)}
      />
      {!query.trim() && recent.length > 0 && <p class="hint">Recientes</p>}
      <ul class="pick-list">
        {items.map((e) => (
          <li key={e.exerciseId}>
            <button type="button" onClick={() => pick(e, false)}>
              <strong>{e.name}</strong>
              {e.warmup && <small class="tag tag-warmup">calentamiento</small>}
              {query.trim() && normalize(e.matchedAlias) !== normalize(e.name) && (
                <small> · “{e.matchedAlias}”</small>
              )}
            </button>
          </li>
        ))}
      </ul>
      {remote.length > 0 && (
        <>
          <p class="hint">¿Querías decir…? (se recordará “{query}”)</p>
          <ul class="pick-list">
            {remote.map((e) => (
              <li key={e.exerciseId}>
                <button type="button" onClick={() => pick(e, true)}><strong>{e.name}</strong></button>
              </li>
            ))}
          </ul>
        </>
      )}
      {query.trim() && !local.length && !remote.length && (
        <p class="hint">{app.online ? 'Sin resultados.' : 'Sin resultados en el catálogo guardado (sin conexión).'}</p>
      )}
      {!app.catalog.length && <p class="hint">El catálogo se descarga la primera vez que hay conexión.</p>}
    </Sheet>
  );
}
