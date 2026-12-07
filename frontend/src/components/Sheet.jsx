// Panel que sube desde abajo (cómodo con el pulgar). Se cierra tocando fuera.
export function Sheet({ title, onClose, children }) {
  return (
    <div class="sheet-backdrop" onClick={(e) => e.target === e.currentTarget && onClose()}>
      <section class="sheet" role="dialog" aria-label={title}>
        <header class="sheet-header">
          <h2>{title}</h2>
          <button type="button" class="icon-btn" onClick={onClose} aria-label="Cerrar">✕</button>
        </header>
        {children}
      </section>
    </div>
  );
}
