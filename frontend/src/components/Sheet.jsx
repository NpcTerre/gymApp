import { useLayoutEffect, useRef } from 'preact/hooks';

// Panel que sube desde abajo (cómodo con el pulgar). Se cierra tocando fuera o con Escape.
export function Sheet({ title, onClose, children }) {
  const ref = useRef(null);
  const close = useRef(onClose);
  close.current = onClose;

  // el foco entra en el panel al abrirlo y vuelve a donde estaba al cerrarlo
  useLayoutEffect(() => {
    const before = document.activeElement;
    const panel = ref.current;
    if (!panel.contains(before)) (panel.querySelector('[autofocus]') ?? panel).focus();
    const onKey = (e) => e.key === 'Escape' && close.current();
    window.addEventListener('keydown', onKey);
    return () => {
      window.removeEventListener('keydown', onKey);
      if (before?.isConnected && !panel.contains(before)) before.focus({ preventScroll: true });
    };
  }, []);

  return (
    <div class="sheet-backdrop" onClick={(e) => e.target === e.currentTarget && onClose()}>
      <section class="sheet" role="dialog" aria-modal="true" aria-label={title} tabIndex={-1} ref={ref}>
        <header class="sheet-header">
          <h2>{title}</h2>
          <button type="button" class="icon-btn" onClick={onClose} aria-label="Cerrar">✕</button>
        </header>
        {children}
      </section>
    </div>
  );
}
