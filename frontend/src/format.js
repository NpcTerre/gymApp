const rtf = new Intl.RelativeTimeFormat('es', { numeric: 'auto' });
const dayFormat = new Intl.DateTimeFormat('es-ES', { weekday: 'short', day: 'numeric', month: 'short' });
const shortDate = new Intl.DateTimeFormat('es-ES', { day: 'numeric', month: 'short' });

export function daysAgo(iso, now = new Date()) {
  const start = (d) => new Date(d.getFullYear(), d.getMonth(), d.getDate());
  const days = Math.round((start(now) - start(new Date(iso))) / 86_400_000);
  return rtf.format(-days, 'day');
}

export function formatDay(iso) {
  return dayFormat.format(new Date(iso));
}

export function formatShortDate(d) {
  return shortDate.format(d instanceof Date ? d : new Date(d));
}

/** 75 -> "1:15" */
export function formatDuration(seconds) {
  const s = Math.max(0, Math.floor(seconds));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const ss = String(s % 60).padStart(2, '0');
  return h ? `${h}:${String(m).padStart(2, '0')}:${ss}` : `${m}:${ss}`;
}
