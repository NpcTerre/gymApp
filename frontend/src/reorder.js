// Cuentas para reordenar una lista arrastrando, sin interfaz (se testean sin navegador).
// slots: [{ top, height }] de cada tarjeta en su sitio original, de arriba abajo.

/**
 * Posición en la que caería la tarjeta `from` si se ha movido `offset` píxeles.
 * Adelanta a otra cuando su borde pasa de la mitad de esa otra.
 */
export function dropIndex(slots, from, offset) {
  const top = slots[from].top + offset;
  const bottom = top + slots[from].height;
  let to = from;
  slots.forEach((s, i) => {
    const middle = s.top + s.height / 2;
    if (i < from && top < middle) to--;
    if (i > from && bottom > middle) to++;
  });
  return to;
}

/** Cuánto se aparta la tarjeta `i` para dejar hueco mientras `from` pasa a `to`. */
export function shiftFor(slots, i, from, to) {
  if (i === from || from === to) return 0;
  // lo que ocupa la tarjeta arrastrada, separación incluida
  const space = from + 1 < slots.length
    ? slots[from + 1].top - slots[from].top
    : slots[from].top + slots[from].height - (slots[from - 1].top + slots[from - 1].height);
  if (i > from && i <= to) return -space;
  if (i < from && i >= to) return space;
  return 0;
}
