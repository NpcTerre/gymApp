import { useEffect, useRef, useState } from 'preact/hooks';
import { linear, nearestIndex, niceTicks } from '../chart-scale.js';
import { formatShortDate } from '../format.js';
import { formatKg } from '../session.js';

const HEIGHT = 220;
const M = { top: 12, right: 16, bottom: 28, left: 44 };

/**
 * Gráfico de línea de una sola serie (SVG a mano, sin librerías). Al tocar o
 * pasar el ratón se muestra el punto más cercano con su fecha y valor.
 */
export function LineChart({ points, unit = 'kg', name }) {
  const ref = useRef(null);
  const [width, setWidth] = useState(340);
  const [hover, setHover] = useState(null);

  useEffect(() => {
    const el = ref.current;
    if (!el) return undefined;
    const ro = new ResizeObserver(([entry]) => setWidth(Math.max(240, entry.contentRect.width)));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  if (!points.length) return <div ref={ref} class="chart-empty">Sin datos en este periodo.</div>;

  const xs0 = points.map((p) => p.date.getTime());
  const ys0 = points.map((p) => p.value);
  const ticks = niceTicks(Math.min(...ys0), Math.max(...ys0));
  const x = linear([Math.min(...xs0), Math.max(...xs0)], [M.left, width - M.right]);
  const y = linear([ticks[0], ticks[ticks.length - 1]], [HEIGHT - M.bottom, M.top]);
  const xs = xs0.map(x);
  const path = points.map((p, i) => `${i ? 'L' : 'M'}${xs[i].toFixed(1)},${y(p.value).toFixed(1)}`).join('');

  // etiquetas de fecha: primera, última y un par en medio
  const dateIdx = [];
  for (const i of [0, Math.round((points.length - 1) / 3), Math.round((2 * (points.length - 1)) / 3), points.length - 1]) {
    const prev = dateIdx[dateIdx.length - 1];
    if (prev === undefined || xs[i] - xs[prev] > 60) dateIdx.push(i);
    else if (i === points.length - 1 && dateIdx.length > 1) dateIdx[dateIdx.length - 1] = i;
  }

  const onPointer = (e) => {
    const rect = e.currentTarget.getBoundingClientRect();
    setHover(nearestIndex(xs, ((e.clientX - rect.left) / rect.width) * width));
  };

  const h = hover != null ? points[hover] : null;
  const last = points.length - 1;

  return (
    <div ref={ref} class="chart">
      <svg
        width={width}
        height={HEIGHT}
        viewBox={`0 0 ${width} ${HEIGHT}`}
        role="img"
        aria-label={`${name}: de ${formatKg(ys0[0])} a ${formatKg(ys0[last])} ${unit}`}
        onPointerMove={onPointer}
        onPointerDown={onPointer}
        onPointerLeave={() => setHover(null)}
      >
        {ticks.map((t) => (
          <g key={t}>
            <line class="grid" x1={M.left} x2={width - M.right} y1={y(t)} y2={y(t)} />
            <text class="axis" x={M.left - 6} y={y(t)} dy="0.32em" text-anchor="end">{formatKg(t)}</text>
          </g>
        ))}
        {dateIdx.map((i) => (
          <text key={i} class="axis" x={xs[i]} y={HEIGHT - 8} text-anchor={i === 0 ? 'start' : i === last ? 'end' : 'middle'}>
            {formatShortDate(points[i].date)}
          </text>
        ))}
        <path class="series" d={path} />
        {h == null && <circle class="dot" cx={xs[last]} cy={y(ys0[last])} r={4} />}
        {h && (
          <g>
            <line class="crosshair" x1={xs[hover]} x2={xs[hover]} y1={M.top} y2={HEIGHT - M.bottom} />
            <circle class="dot" cx={xs[hover]} cy={y(h.value)} r={5} />
          </g>
        )}
      </svg>
      {h && (
        <div
          class="tooltip"
          style={{ left: `${Math.min(Math.max(xs[hover], 70), width - 70)}px` }}
        >
          <strong>{formatKg(h.value)} {unit}</strong>
          <span>{formatShortDate(h.date)}{h.detail ? ` · ${h.detail}` : ''}</span>
        </div>
      )}
    </div>
  );
}
