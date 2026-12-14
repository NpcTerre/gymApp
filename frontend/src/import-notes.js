// Lógica de la pantalla "Importar notas" (sin Preact, para poder probarla).
// El servidor lee las notas y sugiere un ejercicio para cada nombre; aquí se
// guardan las decisiones del usuario hasta que confirma la importación.

/** Decisión inicial: la coincidencia exacta que trae el servidor, o pendiente. */
export function initialDecisions(names) {
  const out = {};
  for (const n of names) {
    const exact = n.exerciseId != null && n.suggestions.find((s) => s.exerciseId === n.exerciseId);
    out[n.key] = exact ? { exerciseId: exact.exerciseId, name: exact.name } : null;
  }
  return out;
}

/** Conserva lo ya decidido al volver a analizar (p. ej. tras cambiar el año). */
export function mergeDecisions(names, previous) {
  const fresh = initialDecisions(names);
  for (const key of Object.keys(fresh)) {
    if (previous?.[key] !== undefined && previous[key] !== null) fresh[key] = previous[key];
  }
  return fresh;
}

export const IGNORE = { ignore: true };

export function pendingCount(decisions) {
  return Object.values(decisions).filter((d) => d == null).length;
}

/** Cuerpo para POST /api/import/notes (las pendientes no se envían: no se importan). */
export function toRequest(decisions) {
  return Object.entries(decisions)
    .filter(([, d]) => d != null)
    .map(([key, d]) => (d.ignore ? { key, ignore: true } : { key, exerciseId: d.exerciseId }));
}

/** Resumen de lo que se va a importar con las decisiones actuales. */
export function summarize(preview, decisions) {
  let sessions = 0;
  let sets = 0;
  let skipped = 0;
  let first = null;
  let last = null;
  for (const s of preview.sessions) {
    const kept = s.exercises.filter((e) => decisions[e.key] && !decisions[e.key].ignore && e.sets.length);
    skipped += s.exercises.filter((e) => e.sets.length && (!decisions[e.key] || decisions[e.key].ignore)).length;
    if (!kept.length) continue;
    sessions++;
    sets += kept.reduce((n, e) => n + e.sets.length, 0);
    first = first && first < s.date ? first : s.date;
    last = last && last > s.date ? last : s.date;
  }
  return { sessions, sets, skipped, first, last };
}

/** "2026-03-14" -> Date local (sin desfase de zona horaria). */
export function localDate(iso) {
  const [y, m, d] = iso.split('-').map(Number);
  return new Date(y, m - 1, d);
}
