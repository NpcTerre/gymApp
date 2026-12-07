// Medidas corporales: lógica pura (sin Preact) para poder testearla.
//
// Las fechas son strings 'AAAA-MM-DD' en hora local: una medida es de un día,
// no de un instante, y así no hay sorpresas con husos horarios.

/** Todas las medidas posibles, en el orden en que se muestran por defecto. */
export const FIELDS = [
  { key: 'weightKg', min: 30, max: 300, label: 'Peso', unit: 'kg', step: 0.1, kind: 'peso' },
  { key: 'waistCm', min: 40, max: 200, label: 'Cintura', unit: 'cm', step: 0.5, kind: 'cinta', help: 'A la altura del ombligo, sin apretar el abdomen' },
  { key: 'chestCm', min: 50, max: 200, label: 'Pecho', unit: 'cm', step: 0.5, kind: 'cinta', help: 'Por la parte más ancha, con los brazos relajados' },
  { key: 'armCm', min: 15, max: 70, label: 'Brazo', unit: 'cm', step: 0.5, kind: 'cinta', help: 'Bíceps contraído, por la parte más ancha' },
  { key: 'thighCm', min: 25, max: 100, label: 'Muslo', unit: 'cm', step: 0.5, kind: 'cinta', help: 'Un palmo por encima de la rodilla, siempre en el mismo punto' },
  { key: 'hipCm', min: 50, max: 200, label: 'Cadera', unit: 'cm', step: 0.5, kind: 'cinta', help: 'Por la parte más saliente de los glúteos' },
  { key: 'shouldersCm', min: 70, max: 200, label: 'Hombros', unit: 'cm', step: 0.5, kind: 'cinta' },
  { key: 'neckCm', min: 20, max: 70, label: 'Cuello', unit: 'cm', step: 0.5, kind: 'cinta' },
  { key: 'forearmCm', min: 15, max: 60, label: 'Antebrazo', unit: 'cm', step: 0.5, kind: 'cinta' },
  { key: 'calfCm', min: 20, max: 70, label: 'Gemelo', unit: 'cm', step: 0.5, kind: 'cinta' },
  { key: 'bodyFatPct', min: 2, max: 70, label: '% grasa', unit: '%', step: 0.5, kind: 'cinta', help: 'De báscula de bioimpedancia o pliegues: compara siempre con el mismo método' },
  { key: 'heightCm', min: 100, max: 230, label: 'Altura', unit: 'cm', step: 0.5, kind: 'fija', help: 'Basta con apuntarla una vez' },
];
export const FIELD = Object.fromEntries(FIELDS.map((f) => [f.key, f]));

export const DEFAULT_SETTINGS = {
  fields: ['weightKg', 'waistCm', 'chestCm', 'armCm', 'thighCm', 'hipCm'],
  weighEveryDays: 7,
  measureEveryDays: 14,
};

const pad = (n) => String(n).padStart(2, '0');

export function isoDay(d = new Date()) {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/** Días enteros entre dos fechas 'AAAA-MM-DD' (b - a). */
export function daysBetween(a, b) {
  return Math.round((Date.parse(`${b}T00:00:00Z`) - Date.parse(`${a}T00:00:00Z`)) / 86_400_000);
}

/** Lunes de la semana de esa fecha. */
export function weekStart(day) {
  const d = new Date(`${day}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() - ((d.getUTCDay() + 6) % 7));
  return d.toISOString().slice(0, 10);
}

const num = (v) => (v == null || v === '' ? null : Number(v));

/** Medidas del servidor + las locales aún sin enviar (por día), de más antigua a más reciente. */
export function mergeMeasurements(server, local, pendingKeys) {
  const byDay = new Map(server.map((m) => [m.measuredOn, m]));
  for (const m of local) {
    if (!byDay.has(m.measuredOn) || pendingKeys.has(`body:${m.measuredOn}`)) {
      if (m.deleted) byDay.delete(m.measuredOn);
      else byDay.set(m.measuredOn, m);
    }
  }
  return [...byDay.values()]
    .filter((m) => !m.deleted)
    .sort((a, b) => (a.measuredOn < b.measuredOn ? -1 : 1));
}

/** Último valor conocido de una medida (o null). */
export function latest(measurements, key) {
  for (let i = measurements.length - 1; i >= 0; i--) {
    const v = num(measurements[i][key]);
    if (v != null) return { value: v, day: measurements[i].measuredOn };
  }
  return null;
}

/** Serie de una medida: [{day, value}] sólo con los días que la tienen. */
export function seriesOf(measurements, key) {
  return measurements
    .filter((m) => num(m[key]) != null)
    .map((m) => ({ day: m.measuredOn, value: num(m[key]) }));
}

/**
 * Peso medio por semana (lunes a domingo). El peso diario baila ±1 kg por
 * agua, sal y comida; la media semanal es la que muestra la tendencia real.
 */
export function weeklyAverages(measurements) {
  const weeks = new Map();
  for (const { day, value } of seriesOf(measurements, 'weightKg')) {
    const w = weekStart(day);
    const acc = weeks.get(w) ?? { week: w, sum: 0, n: 0 };
    acc.sum += value;
    acc.n += 1;
    weeks.set(w, acc);
  }
  return [...weeks.values()]
    .sort((a, b) => (a.week < b.week ? -1 : 1))
    .map(({ week, sum, n }) => ({ week, value: Math.round((sum / n) * 100) / 100, weighIns: n }));
}

/**
 * Tendencia en kg por semana: pendiente por mínimos cuadrados de las medias
 * semanales de las últimas `weeks` semanas con datos. null si hay menos de 2.
 */
export function weightTrend(weekly, weeks = 4) {
  const pts = weekly.slice(-weeks);
  if (pts.length < 2) return null;
  const xs = pts.map((p) => daysBetween(pts[0].week, p.week) / 7);
  const ys = pts.map((p) => p.value);
  const mx = xs.reduce((a, b) => a + b, 0) / xs.length;
  const my = ys.reduce((a, b) => a + b, 0) / ys.length;
  let sxy = 0;
  let sxx = 0;
  for (let i = 0; i < xs.length; i++) {
    sxy += (xs[i] - mx) * (ys[i] - my);
    sxx += (xs[i] - mx) ** 2;
  }
  if (sxx === 0) return null;
  const perWeek = sxy / sxx;
  return { perWeek, pctPerWeek: (perWeek / my) * 100, weeks: pts.length };
}

/** Variación de una medida en los últimos `days` días (último valor − el más cercano a esa fecha). */
export function changeOver(measurements, key, days, today = isoDay()) {
  const s = seriesOf(measurements, key);
  if (s.length < 2) return null;
  const last = s[s.length - 1];
  const since = s.filter((p) => daysBetween(p.day, today) >= days);
  const base = since.length ? since[since.length - 1] : s[0];
  if (base === last) return null;
  return { delta: last.value - base.value, from: base.day, to: last.day };
}

/** Medidas de cinta que sigue el usuario (las que no son peso ni altura). */
export function tapeFields(settings) {
  return settings.fields.filter((k) => FIELD[k]?.kind === 'cinta');
}

/**
 * Recordatorio suave: ¿toca pesarse o medirse? Nada de notificaciones: la
 * pestaña muestra un punto y un aviso que se quita en cuanto apuntas.
 */
export function reminders(measurements, settings, today = isoDay()) {
  const status = (lastDay, every) => {
    const since = lastDay ? daysBetween(lastDay, today) : null;
    return { lastDay, since, every, due: since == null || since >= every, inDays: since == null ? 0 : Math.max(0, every - since) };
  };
  const lastWeigh = latest(measurements, 'weightKg')?.day ?? null;
  const tape = tapeFields(settings);
  let lastTape = null;
  for (const m of measurements) if (tape.some((k) => num(m[k]) != null)) lastTape = m.measuredOn;
  return {
    weigh: settings.fields.includes('weightKg') ? status(lastWeigh, settings.weighEveryDays) : null,
    measure: tape.length ? status(lastTape, settings.measureEveryDays) : null,
  };
}

export function anyDue(r) {
  return Boolean(r.weigh?.due || r.measure?.due);
}

/**
 * Indicadores derivados con su referencia. El IMC se incluye pero con aviso:
 * en quien entrena fuerza sobreestima (no distingue músculo de grasa). La
 * relación cintura/altura es mejor indicador de grasa abdominal.
 */
export function indicators(measurements) {
  const w = latest(measurements, 'weightKg')?.value;
  const h = latest(measurements, 'heightCm')?.value;
  const waist = latest(measurements, 'waistCm')?.value;
  const hip = latest(measurements, 'hipCm')?.value;
  const out = [];
  if (w && h) {
    const bmi = w / (h / 100) ** 2;
    out.push({
      id: 'bmi', label: 'IMC', value: bmi, decimals: 1,
      note: bmi < 18.5 ? 'bajo peso' : bmi < 25 ? 'normal' : bmi < 30 ? 'sobrepeso' : 'obesidad',
      help: 'Peso / altura². Con mucha masa muscular da valores altos sin que sobre grasa.',
    });
  }
  if (waist && h) {
    const whtr = waist / h;
    out.push({
      id: 'whtr', label: 'Cintura / altura', value: whtr, decimals: 2,
      note: whtr < 0.5 ? 'saludable (< 0,5)' : whtr < 0.6 ? 'algo alto (0,5–0,6)' : 'alto (≥ 0,6)',
      help: 'Regla sencilla: que la cintura mida menos de la mitad de tu altura.',
    });
  }
  if (waist && hip) {
    out.push({
      id: 'whr', label: 'Cintura / cadera', value: waist / hip, decimals: 2,
      note: 'OMS: < 0,90 hombres, < 0,85 mujeres',
      help: 'Reparto de la grasa: más alto, más grasa abdominal.',
    });
  }
  return out;
}

/**
 * Lectura orientativa de las últimas semanas cruzando peso y cintura. Si el
 * peso sube y la cintura no, lo más probable es que estés ganando músculo.
 */
export function compositionHint(trend, waistChange) {
  if (!trend) return null;
  const kg = trend.perWeek;
  const waist = waistChange?.delta;
  if (Math.abs(kg) < 0.1) return 'Peso estable: estás en mantenimiento.';
  if (kg > 0) {
    if (waist == null) return 'Estás subiendo de peso. Mídete la cintura para saber si es músculo o grasa.';
    if (waist <= 0.5) return 'Subes de peso sin que crezca la cintura: buena señal de que ganas músculo.';
    if (trend.pctPerWeek > 0.5) return 'Subes de peso y de cintura bastante rápido: si buscas volumen limpio, recorta un poco las calorías (lo habitual es +0,25–0,5 % del peso por semana).';
    return 'Subes de peso y algo de cintura: normal en volumen, vigílalo.';
  }
  if (waist != null && waist < 0) return 'Bajan el peso y la cintura: estás perdiendo grasa.';
  if (trend.pctPerWeek < -1) return 'Estás bajando de peso muy rápido (más del 1 % por semana): puedes perder músculo y fuerza.';
  return 'Estás bajando de peso.';
}

/**
 * Lo que se envía al guardar un día. El PUT sustituye la fila entera, así que
 * se parte de lo que ya hubiera ese día y encima va lo editado (un campo
 * vaciado se borra; uno que no se ha tocado se conserva).
 */
export function buildMeasurement(day, existing, edited, notes) {
  const out = { measuredOn: day };
  for (const f of FIELDS) {
    const v = f.key in edited ? edited[f.key] : existing?.[f.key];
    out[f.key] = num(v);
  }
  const n = notes !== undefined ? notes : existing?.notes;
  out.notes = n?.trim() ? n.trim() : null;
  return out;
}

export function isEmptyMeasurement(m) {
  return FIELDS.every((f) => m[f.key] == null);
}

/** Fuerza relativa agrupada por ejercicio: último ratio y cambio desde el primero. */
export function groupRelativeStrength(rows) {
  const by = new Map();
  for (const r of rows) {
    const g = by.get(r.exerciseId) ?? { exerciseId: r.exerciseId, name: r.exerciseName, points: [] };
    g.points.push({ week: r.weekStart, ratio: Number(r.ratio), e1rmKg: Number(r.e1rmKg), bodyWeightKg: Number(r.bodyWeightKg) });
    by.set(r.exerciseId, g);
  }
  return [...by.values()].map((g) => {
    const first = g.points[0];
    const last = g.points[g.points.length - 1];
    return { ...g, last, delta: g.points.length > 1 ? last.ratio - first.ratio : null };
  });
}
