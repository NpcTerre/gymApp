// Campo numérico con botones − / + grandes. Se puede escribir el número también.
export function Stepper({ label, value, step, min = 0, decimals = 2, onChange, suffix }) {
  const round = (n) => Math.round(n * 10 ** decimals) / 10 ** decimals;
  const set = (n) => onChange(Math.max(min, round(n)));
  return (
    <div class="stepper">
      <span class="stepper-label">{label}</span>
      <div class="stepper-row">
        <button type="button" class="step-btn" onClick={() => set(Number(value) - step)} aria-label={`${label} menos ${step}`}>−</button>
        <input
          type="number"
          inputMode="decimal"
          step="any"
          value={value}
          aria-label={label}
          onFocus={(e) => e.currentTarget.select()}
          onInput={(e) => {
            const n = parseFloat(e.currentTarget.value.replace(',', '.'));
            if (!Number.isNaN(n)) onChange(Math.max(min, n));
          }}
        />
        {suffix && <span class="stepper-suffix">{suffix}</span>}
        <button type="button" class="step-btn" onClick={() => set(Number(value) + step)} aria-label={`${label} más ${step}`}>+</button>
      </div>
    </div>
  );
}
