// Arrastrar tarjetas para cambiar su orden. Con Pointer Events: el mismo código
// vale para dedo, ratón y lápiz, sin librerías. Se arrastra desde un asa (no
// desde toda la tarjeta) para que deslizar la lista siga funcionando.
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks';
import { dropIndex, shiftFor } from './reorder.js';

const START_PX = 6; // menos que esto es un toque, no un arrastre
const EDGE_PX = 90; // cerca del borde de la pantalla la página se desplaza sola
const SCROLL_PX = 9;

/**
 * listRef: el <ul>; onMove(from, to): se llama al soltar en otra posición.
 * Al empezar, la lista recibe la clase "dragging" (el CSS pliega las tarjetas)
 * y se miden sus posiciones ya plegadas.
 */
export function useDragReorder(listRef, onMove) {
  const [drag, setDrag] = useState(null); // { from, to, offset, slots }
  const gesture = useRef(null); // lo que no necesita repintar
  const wasDrag = useRef(false);
  const active = drag !== null;

  const update = useCallback(() => {
    const g = gesture.current;
    if (!g?.slots) return;
    const offset = g.y + window.scrollY - g.grab - g.slots[g.from].top;
    setDrag({ from: g.from, to: dropIndex(g.slots, g.from, offset), offset, slots: g.slots });
  }, []);

  useLayoutEffect(() => {
    const g = gesture.current;
    if (!active || !g) return undefined;
    const measure = () => [...listRef.current.children].map((el) => {
      const r = el.getBoundingClientRect();
      return { top: r.top + window.scrollY, height: r.height };
    });
    g.slots = measure();
    // al plegarse, la tarjeta ha cambiado de sitio: se lleva la página hasta el dedo
    g.grab = Math.min(g.grab, g.slots[g.from].height - 8);
    window.scrollTo({ top: g.slots[g.from].top + g.grab - g.y, behavior: 'instant' });
    update();

    let frame = requestAnimationFrame(function scroll() {
      const dy = g.y < EDGE_PX ? -SCROLL_PX : g.y > window.innerHeight - EDGE_PX ? SCROLL_PX : 0;
      if (dy) {
        const before = window.scrollY;
        window.scrollBy({ top: dy, behavior: 'instant' });
        if (window.scrollY !== before) update();
      }
      frame = requestAnimationFrame(scroll);
    });
    return () => cancelAnimationFrame(frame);
  }, [active, listRef, update]);

  const cancel = useCallback(() => {
    gesture.current = null;
    setDrag(null);
  }, []);

  useEffect(() => {
    if (!active) return undefined;
    const onKey = (e) => e.key === 'Escape' && cancel();
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [active, cancel]);

  /** Eventos del asa de la tarjeta `index`; onTap se llama si se toca sin arrastrar. */
  const handleProps = (index, onTap) => ({
    onPointerDown: (e) => {
      if (e.button !== 0 || !e.isPrimary) return;
      wasDrag.current = false;
      e.currentTarget.setPointerCapture(e.pointerId);
      const top = listRef.current.children[index].getBoundingClientRect().top;
      gesture.current = { from: index, startY: e.clientY, y: e.clientY, grab: e.clientY - top, slots: null };
    },
    onPointerMove: (e) => {
      const g = gesture.current;
      if (!g || !e.isPrimary) return;
      g.y = e.clientY;
      if (active) {
        update();
      } else if (Math.abs(g.y - g.startY) > START_PX) {
        wasDrag.current = true;
        setDrag({ from: g.from, to: g.from, offset: 0, slots: null });
      }
    },
    onPointerUp: () => {
      if (drag && drag.from !== drag.to) onMove(drag.from, drag.to);
      cancel();
    },
    onPointerCancel: cancel,
    onContextMenu: (e) => e.preventDefault(), // mantener pulsado no abre el menú del móvil
    onClick: () => {
      if (!wasDrag.current) onTap();
      wasDrag.current = false;
    },
  });

  /** Desplazamiento de cada tarjeta mientras se arrastra. */
  const itemStyle = (index) => {
    if (!drag?.slots) return undefined;
    const y = index === drag.from ? drag.offset : shiftFor(drag.slots, index, drag.from, drag.to);
    return { transform: `translateY(${y}px)` };
  };

  return { dragging: active, dragIndex: drag?.from ?? null, handleProps, itemStyle };
}
