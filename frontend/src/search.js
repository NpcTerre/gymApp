// Búsqueda de ejercicios en el móvil, sin red, sobre el catálogo descargado
// (GET /api/exercises/catalog). Misma idea que gym_normalize() en PostgreSQL:
// minúsculas, sin tildes ni signos. La búsqueda difusa con erratas la sigue
// haciendo el servidor cuando hay conexión.

export function normalize(text) {
  return (text ?? '')
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, ' ')
    .trim();
}

/**
 * Puntúa cómo encaja la consulta con un alias:
 * 3 = idéntico, 2 = el alias empieza por la consulta,
 * 1 = todas las palabras de la consulta aparecen (como prefijo de alguna palabra), 0 = nada.
 */
export function scoreAlias(query, alias) {
  if (!query) return 0;
  if (alias === query) return 3;
  if (alias.startsWith(query)) return 2;
  const words = alias.split(' ');
  const ok = query.split(' ').every((q) => words.some((w) => w.startsWith(q)));
  return ok ? 1 : 0;
}

/**
 * @param catalog  [{exerciseId, name, equipment, primaryMuscle, aliases: [..]}]
 * @param recentIds ids usados hace poco: desempatan a favor de lo habitual
 */
export function searchCatalog(catalog, query, { limit = 8, recentIds = [] } = {}) {
  const q = normalize(query);
  if (!q) return [];
  const recentRank = new Map(recentIds.map((id, i) => [id, i]));
  const results = [];
  for (const ex of catalog) {
    let best = 0;
    let matched = ex.name;
    for (const alias of [ex.name, ...(ex.aliases ?? [])]) {
      const s = scoreAlias(q, normalize(alias));
      if (s > best) {
        best = s;
        matched = alias;
      }
    }
    if (best > 0) results.push({ ...ex, matchedAlias: matched, score: best });
  }
  const rank = (r) => recentRank.get(r.exerciseId) ?? Number.MAX_SAFE_INTEGER;
  results.sort((a, b) => b.score - a.score || rank(a) - rank(b) || a.name.localeCompare(b.name));
  return results.slice(0, limit);
}
