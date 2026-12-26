// Métricas y sugerencias de carga en el cliente: funciones puras sobre lo que
// devuelve la API (/api/training/load-suggestions, /api/metrics/muscle-volume
// y /api/metrics/records). Las reglas de carga se calculan en el servidor
// (LoadProgression.java); aquí sólo se deciden cuándo valen y cómo se aplican
// al plan de la sesión.
import { formatKg } from './session.js';

export const GOALS = [
  { id: 'hipertrofia', label: 'Hipertrofia', help: '10–20 series por músculo y semana; 6–10 reps en básicos, 8–12 en aislamiento' },
  { id: 'fuerza', label: 'Fuerza', help: '6–10 series por músculo y semana; 3–6 reps en básicos, 6–10 en aislamiento' },
  { id: 'mantenimiento', label: 'Mantenimiento', help: '4–8 series por músculo y semana: conservar lo ganado con poco tiempo' },
];

export const AREA_LABELS = { hombro: 'Hombro', rodilla: 'Rodilla', lumbar: 'Lumbar', codo: 'Codo' };

/** Gimnasio actual de los ajustes (/api/training/settings), o null. */
export function currentGym(settings) {
  return settings?.gyms?.find((g) => g.current) ?? null;
}

export const ACTIONS = {
  SUBIR: { icon: '↑', label: 'Subir', cls: 'up' },
  MANTENER: { icon: '=', label: 'Mantener', cls: 'same' },
  BAJAR: { icon: '↓', label: 'Bajar', cls: 'down' },
  RETOMAR: { icon: '↺', label: 'Retomar', cls: 'back' },
};

/** Ejercicios en los que el peso es ayuda (dominadas asistidas, curl nórdico): menos kilos es mejor. */
export function isAssisted(loadType) {
  return loadType === 'corporal_asistida';
}

const ASSISTED_ACTIONS = {
  ...ACTIONS,
  SUBIR: { icon: '↓', label: 'Menos asistencia', cls: 'up' },
  BAJAR: { icon: '↑', label: 'Más asistencia', cls: 'down' },
};

/** Icono, etiqueta y color de una sugerencia. */
export function actionOf(s) {
  return (isAssisted(s.loadType) ? ASSISTED_ACTIONS : ACTIONS)[s.action] ?? ACTIONS.MANTENER;
}

/** "60 kg"; en los asistidos, "20 kg de asistencia" o "sin asistencia". */
export function loadText(weightKg, loadType) {
  if (!isAssisted(loadType)) return `${formatKg(weightKg)} kg`;
  return Number(weightKg) === 0 ? 'sin asistencia' : `${formatKg(weightKg)} kg de asistencia`;
}

// --- Volumen por músculo ------------------------------------------------------

/** 'nada' | 'bajo' | 'ok' | 'alto' frente al rango objetivo de series semanales. */
export function volumeStatus(sets, min, max) {
  const n = Number(sets);
  if (n <= 0) return 'nada';
  if (n < Number(min)) return 'bajo';
  if (n > Number(max)) return 'alto';
  return 'ok';
}

/**
 * Filas del panel para una semana (índice en data.weeks) o, con average = N,
 * la media de las N semanas que acaban en ella. Primero los músculos con
 * series; los que no se han tocado, al final.
 */
export function volumeRows(data, weekIndex, average = 1) {
  if (!data?.muscles?.length) return [];
  const from = Math.max(0, weekIndex - average + 1);
  const span = weekIndex - from + 1;
  const mean = (arr) => arr.slice(from, weekIndex + 1).reduce((a, b) => a + Number(b), 0) / span;
  return data.muscles
    .map((m) => {
      const sets = Math.round(mean(m.effectiveSets) * 10) / 10;
      const direct = Math.round(mean(m.directSets) * 10) / 10;
      return {
        code: m.muscleCode,
        name: m.muscleName,
        region: m.bodyRegion,
        sets,
        direct,
        min: Number(m.minSets),
        max: Number(m.maxSets),
        custom: m.customTarget,
        status: volumeStatus(sets, m.minSets, m.maxSets),
      };
    })
    .sort((a, b) => (b.sets > 0) - (a.sets > 0) || b.sets - a.sets || a.name.localeCompare(b.name, 'es'));
}

/** Resumen de una línea: "6 músculos en objetivo, 3 por debajo". */
export function volumeSummary(rows) {
  const count = (s) => rows.filter((r) => r.status === s).length;
  const parts = [];
  if (count('ok')) parts.push(`${count('ok')} en objetivo`);
  if (count('bajo')) parts.push(`${count('bajo')} por debajo`);
  if (count('alto')) parts.push(`${count('alto')} por encima`);
  if (count('nada')) parts.push(`${count('nada')} sin series`);
  return parts.join(' · ');
}

/** Índice de la última semana con alguna serie (para no abrir el panel en una semana vacía). */
export function lastActiveWeek(data) {
  if (!data?.weeks?.length) return 0;
  for (let i = data.weeks.length - 1; i >= 0; i--) {
    if (data.muscles.some((m) => Number(m.effectiveSets[i]) > 0)) return i;
  }
  return data.weeks.length - 1;
}

// --- Sugerencias de carga -----------------------------------------------------

/**
 * Sugerencia vigente para un ejercicio. Se descarta si el historial tiene una
 * sesión de ese ejercicio más reciente que la que usó el servidor (p. ej.
 * apuntada sin conexión): entonces la sugerencia ya no es la buena.
 */
export function suggestionFor(suggestions, exerciseId, history = []) {
  const s = suggestions?.find((x) => x.exerciseId === exerciseId);
  if (!s) return null;
  const newer = history.some((h) => h.startedAt > s.basedOnStartedAt
    && h.exercises.some((e) => e.exerciseId === exerciseId && e.sets.some((set) => set.setType !== 'calentamiento')));
  return newer ? null : s;
}

/** "↑ 62,5 kg × 6": lo que se propone, en corto. */
export function suggestionText(s) {
  const a = actionOf(s);
  const kg = Number(s.weightKg) === 0 && s.loadType === 'corporal_lastre' ? 'sin lastre' : loadText(s.weightKg, s.loadType);
  return `${a.icon} ${kg} × ${s.repsTarget}`;
}

const roundTo = (kg, inc) => Math.max(0, Math.floor(kg / inc + 1e-9) * inc);

/**
 * Aplica la sugerencia al plan de un ejercicio (series previstas). La serie
 * o series con el peso de trabajo pasan al peso y repeticiones sugeridos; las
 * demás (pirámides, back-off) se mueven en proporción para conservar la forma.
 */
export function applySuggestion(sets, s) {
  if (!s || !sets?.length) return sets;
  const prev = Number(s.previousWeightKg);
  const next = Number(s.weightKg);
  const inc = Number(s.incrementKg) || 2.5;
  const ratio = prev > 0 ? next / prev : 1;
  const lighter = s.action === 'BAJAR' || s.action === 'RETOMAR';
  const clampReps = (r) => Math.min(s.repMax, Math.max(s.repMin, r));

  return sets.map((set) => {
    const w = Number(set.weightKg);
    if (set.setType === 'calentamiento') {
      return lighter && ratio !== 1 ? { ...set, weightKg: roundTo(w * ratio, 2.5) } : set;
    }
    if (w === prev) {
      const reps = s.action === 'MANTENER' ? Math.max(set.reps, s.repsTarget)
        : s.action === 'SUBIR' ? s.repsTarget
          : clampReps(set.reps);
      return { ...set, weightKg: next, reps };
    }
    if (s.action === 'SUBIR' && s.loadType !== 'corporal_asistida') return { ...set, weightKg: w + (next - prev) };
    if (lighter && ratio !== 1) return { ...set, weightKg: roundTo(w * ratio, inc) };
    return set;
  });
}

// --- Récords ------------------------------------------------------------------

/** 1RM estimado de Epley (como en la vista SQL: sólo hasta 12 repeticiones). */
export function epley(weightKg, reps) {
  const w = Number(weightKg);
  if (reps === 1) return w;
  if (reps > 12 || w <= 0) return null;
  return Math.round(w * (1 + reps / 30) * 10) / 10;
}

/**
 * ¿Alguna serie hecha hoy supera el récord? Con carga externa, más 1RM o más
 * peso; en los asistidos, menos asistencia que nunca. En dominadas o fondos
 * no se avisa: la carga real depende del peso corporal.
 */
export function newRecords(sets, record) {
  if (!record) return [];
  const done = sets.filter((s) => s.done && s.setType !== 'calentamiento');
  if (isAssisted(record.loadType)) {
    const least = Math.min(...done.map((s) => Number(s.weightKg)));
    return least < Number(record.maxWeightKg) ? [{ kind: 'asistencia', value: least }] : [];
  }
  if (record.loadType !== 'externa') return [];
  const found = [];
  const bestE1rm = Math.max(0, ...done.map((s) => epley(s.weightKg, s.reps) ?? 0));
  if (record.bestE1rmKg != null && bestE1rm > Number(record.bestE1rmKg)) found.push({ kind: 'e1rm', value: bestE1rm });
  const heaviest = Math.max(0, ...done.map((s) => Number(s.weightKg)));
  if (heaviest > Number(record.maxWeightKg)) found.push({ kind: 'peso', value: heaviest });
  return found;
}
