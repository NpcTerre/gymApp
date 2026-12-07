import { useState } from 'preact/hooks';
import { apiPost } from '../api.js';
import { addDoneSets, summarizeSets } from '../session.js';
import { ExercisePicker } from './ExercisePicker.jsx';
import { Sheet } from './Sheet.jsx';

const EXAMPLE = 'Press Plano Libre 40-10/50-8/45-8\nsentadilla c60-5 100-5x3 r2';

/**
 * Entrada rápida con la notación del bloc de notas. El servidor la interpreta
 * (POST /api/quick-log/parse) y aquí se revisa antes de añadirla: qué
 * ejercicio es y qué series ha entendido.
 */
export function QuickEntry({ app, onClose }) {
  const [text, setText] = useState('');
  const [lines, setLines] = useState(null);
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(false);
  const [choosingFor, setChoosingFor] = useState(null);

  const parse = async () => {
    setBusy(true);
    setError(null);
    try {
      const result = await apiPost('/api/quick-log/parse', { text });
      setLines(result.map((r) => ({ ...r, chosen: r.candidates[0] ?? null })));
    } catch {
      setError('No se ha podido interpretar. ¿Hay conexión?');
    } finally {
      setBusy(false);
    }
  };

  const choose = (i, exercise) => {
    setLines((ls) => ls.map((l, j) => (j === i ? { ...l, chosen: exercise, changed: true } : l)));
  };

  const usable = (lines ?? []).filter((l) => l.chosen && l.parsed.sets.length);

  const add = () => {
    let draft = app.draft;
    for (const l of usable) {
      draft = addDoneSets(draft, { exerciseId: l.chosen.exerciseId, name: l.chosen.name }, l.parsed.sets);
      // si no era una coincidencia exacta, lo escrito pasa a ser un alias tuyo
      if (l.parsed.exerciseText && (l.changed || l.chosen.score < 1)) {
        app.learnAlias(l.chosen.exerciseId, l.parsed.exerciseText);
      }
    }
    app.setDraft(draft);
    onClose();
  };

  if (choosingFor != null) {
    return (
      <ExercisePicker
        app={app}
        title={`¿Qué es “${lines[choosingFor].parsed.exerciseText}”?`}
        onPick={(e) => { choose(choosingFor, e); setChoosingFor(null); }}
        onClose={() => setChoosingFor(null)}
      />
    );
  }

  return (
    <Sheet title="Texto rápido" onClose={onClose}>
      {!lines && (
        <>
          <textarea
            rows={4}
            value={text}
            placeholder={EXAMPLE}
            autoFocus
            onInput={(e) => setText(e.currentTarget.value)}
          />
          <p class="hint">Una línea por ejercicio: <code>peso-reps</code>, <code>c</code> = calentamiento, <code>x3</code> = 3 series, <code>r2</code> = RIR 2.</p>
          {!app.online && <p class="warn">Sin conexión: el texto se interpreta en el servidor. Mientras, usa los botones.</p>}
          {error && <p class="warn">{error}</p>}
          <button type="button" class="primary big" disabled={!text.trim() || busy || !app.online} onClick={parse}>
            {busy ? 'Interpretando…' : 'Interpretar'}
          </button>
        </>
      )}
      {lines && (
        <>
          <ul class="parsed">
            {lines.map((l, i) => (
              <li key={i}>
                <div class="parsed-raw"><code>{l.parsed.raw}</code></div>
                <div class="parsed-exercise">
                  {l.chosen ? <strong>{l.chosen.name}</strong> : <span class="warn">Ejercicio sin identificar</span>}
                  {l.chosen && l.chosen.score < 1 && !l.changed && <small> (sugerido)</small>}
                </div>
                <div class="chips">
                  {l.candidates.filter((c) => c.exerciseId !== l.chosen?.exerciseId).map((c) => (
                    <button type="button" class="chip" key={c.exerciseId} onClick={() => choose(i, c)}>{c.name}</button>
                  ))}
                  <button type="button" class="chip" onClick={() => setChoosingFor(i)}>Otro…</button>
                </div>
                <div class="parsed-sets">{l.parsed.sets.length ? summarizeSets(l.parsed.sets.map((s) => ({ ...s, setType: s.type }))) : 'Sin series'}</div>
                {l.parsed.warnings.map((w) => <p class="warn" key={w}>No entendido: {w}</p>)}
              </li>
            ))}
          </ul>
          <div class="row">
            <button type="button" onClick={() => setLines(null)}>Editar texto</button>
            <button type="button" class="primary" disabled={!usable.length} onClick={add}>
              Añadir {usable.length} {usable.length === 1 ? 'ejercicio' : 'ejercicios'}
            </button>
          </div>
        </>
      )}
    </Sheet>
  );
}
