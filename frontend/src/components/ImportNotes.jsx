import { useEffect, useState } from 'preact/hooks';
import { countImportedNotes, importNotes, previewNotesImport, undoNotesImport } from '../api.js';
import { formatDay } from '../format.js';
import {
  IGNORE, localDate, mergeDecisions, pendingCount, summarize, toRequest,
} from '../import-notes.js';
import { summarizeSets } from '../session.js';
import { ExercisePicker } from './ExercisePicker.jsx';

const PICK = '__buscar__';
const SKIP = '__ignorar__';

/**
 * Importar notas antiguas (bloc de notas del móvil, un .txt...) a la cuenta
 * con la que se ha entrado. 1) pegar o elegir ficheros, 2) vista previa con
 * cada nombre asignado a un ejercicio del catálogo, 3) importar. Se puede deshacer.
 */
export function ImportNotes({ app }) {
  const [open, setOpen] = useState(false);
  const [text, setText] = useState('');
  const [files, setFiles] = useState([]);
  const [year, setYear] = useState('');
  const [preview, setPreview] = useState(null);
  const [decisions, setDecisions] = useState({});
  const [picking, setPicking] = useState(null);
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState(null);
  const [imported, setImported] = useState(0);
  const [confirmUndo, setConfirmUndo] = useState(false);

  useEffect(() => {
    if (open) countImportedNotes().then((r) => setImported(r.imported)).catch(() => {});
  }, [open]);

  const notes = () => [
    ...(text.trim() ? [{ name: 'notas', text }] : []),
    ...files,
  ];

  async function run(fn) {
    setBusy(true);
    setMsg(null);
    try {
      await fn();
    } catch (err) {
      setMsg({ ok: false, text: err.status ? err.message : 'No se puede conectar con el servidor. ¿Hay conexión?' });
    } finally {
      setBusy(false);
    }
  }

  function analyze(e) {
    e?.preventDefault();
    if (!notes().length) {
      setMsg({ ok: false, text: 'Pega tus notas o elige algún fichero.' });
      return;
    }
    run(async () => {
      const p = await previewNotesImport(notes(), year ? Number(year) : null);
      setPreview(p);
      setDecisions((prev) => mergeDecisions(p.names, prev));
    });
  }

  async function readFiles(e) {
    const list = await Promise.all([...e.currentTarget.files].map(async (f) => ({ name: f.name, text: await f.text() })));
    setFiles(list);
  }

  function choose(name, value) {
    if (value === PICK) {
      setPicking(name);
      return;
    }
    const pick = value === SKIP ? IGNORE
      : value === '' ? null
        : { exerciseId: Number(value), name: name.suggestions.find((s) => String(s.exerciseId) === value)?.name };
    setDecisions((d) => ({ ...d, [name.key]: pick }));
  }

  function doImport() {
    run(async () => {
      const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
      const r = await importNotes(notes(), year ? Number(year) : null, toRequest(decisions), zone);
      setMsg({
        ok: true,
        text: `Importados ${r.sessions} entrenos con ${r.sets} series`
          + (r.replaced ? ` (${r.replaced} ya estaban y se han actualizado)` : '') + '.',
      });
      setPreview(null);
      setText('');
      setFiles([]);
      setImported((await countImportedNotes()).imported);
      app.refresh();
    });
  }

  function undo() {
    if (!confirmUndo) {
      setConfirmUndo(true);
      return;
    }
    run(async () => {
      const r = await undoNotesImport();
      setConfirmUndo(false);
      setImported(0);
      setMsg({ ok: true, text: `Borrados ${r.deleted} entrenos importados. Lo apuntado desde la app sigue igual.` });
      app.refresh();
    });
  }

  const feedback = msg && <p class={msg.ok ? 'hint' : 'error'} role={msg.ok ? 'status' : 'alert'}>{msg.text}</p>;

  return (
    <details class="card import-notes" onToggle={(e) => setOpen(e.currentTarget.open)}>
      <summary>Importar notas antiguas</summary>
      {!preview && (
        <form onSubmit={analyze}>
          <p class="hint">
            Pega los entrenos que tengas apuntados (bloc de notas, WhatsApp…) o elige los ficheros. Se entienden
            formatos como <code>12/3 Press banca 60-8/65-6</code> o
            «Registro: primera serie 12 reps con 35kg». Antes de guardar verás lo que se ha entendido.
          </p>
          <label>
            Notas
            <textarea rows={8} value={text} onInput={(e) => setText(e.currentTarget.value)}
              placeholder={'Día 1 14/03/2026: Empuje\nPress plano: 3 series x 6-10 reps.\n- Registro: primera serie 12 reps con 35kg…'} />
          </label>
          <label>
            O ficheros .txt / .md
            <input type="file" multiple accept=".txt,.md,text/plain,text/markdown" onChange={readFiles} />
          </label>
          <label>
            Año de las primeras notas (sólo si las fechas no lo llevan)
            <input type="number" inputMode="numeric" min={2000} max={2100} placeholder="p. ej. 2025"
              value={year} onInput={(e) => setYear(e.currentTarget.value)} />
          </label>
          {feedback}
          <button type="submit" class="primary" disabled={busy}>{busy ? 'Leyendo…' : 'Ver qué se entiende'}</button>
        </form>
      )}
      {preview && (
        <Preview preview={preview} decisions={decisions} onChoose={choose} year={year} setYear={setYear}
          busy={busy} feedback={feedback} onAnalyze={analyze} onImport={doImport} onBack={() => setPreview(null)} />
      )}
      {!preview && imported > 0 && (
        <section class="import-undo">
          <p class="hint">Tienes {imported} entreno{imported === 1 ? '' : 's'} importado{imported === 1 ? '' : 's'} de notas.</p>
          {confirmUndo && <p class="warn">Se borrarán esos {imported} entrenos (no lo que has apuntado desde la app). ¿Seguro?</p>}
          <button type="button" class="danger small" disabled={busy} onClick={undo}>
            {confirmUndo ? 'Sí, deshacer la importación' : 'Deshacer la importación'}
          </button>
        </section>
      )}
      {picking && (
        <ExercisePicker app={app} title={`¿Qué ejercicio es «${picking.text}»?`}
          onClose={() => setPicking(null)}
          onPick={(ex) => {
            setDecisions((d) => ({ ...d, [picking.key]: { exerciseId: ex.exerciseId, name: ex.name } }));
            setPicking(null);
          }} />
      )}
    </details>
  );
}

function Preview({ preview, decisions, onChoose, year, setYear, busy, feedback, onAnalyze, onImport, onBack }) {
  const sum = summarize(preview, decisions);
  const pending = pendingCount(decisions);
  const names = preview.names;
  const byKey = Object.fromEntries(names.map((n) => [n.key, n]));

  return (
    <div class="import-preview">
      {preview.needsYear && (
        <form class="card failed" onSubmit={onAnalyze}>
          <p class="warn">Hay fechas sin año. Indica el año de las primeras notas y vuelve a leerlas.</p>
          <div class="row">
            <input type="number" inputMode="numeric" min={2000} max={2100} placeholder="Año" required
              value={year} onInput={(e) => setYear(e.currentTarget.value)} />
            <button type="submit" disabled={busy}>Volver a leer</button>
          </div>
        </form>
      )}
      <p>
        {sum.sessions
          ? <>Se importarán <strong>{sum.sessions} entreno{sum.sessions === 1 ? '' : 's'}</strong> con {sum.sets} series
            {sum.first && <> ({formatDay(localDate(sum.first))}{sum.last !== sum.first && <> – {formatDay(localDate(sum.last))}</>})</>}.</>
          : 'Todavía no hay nada que importar.'}
        {preview.existing > 0 && <><br /><small>{preview.existing} ya estaban importados y se actualizarán.</small></>}
      </p>

      <h3>Ejercicios {pending > 0 && <span class="badge badge-pending">{pending} por decidir</span>}</h3>
      <p class="hint">Cada forma de escribir un ejercicio se asigna una vez. Lo asignado a mano se recuerda para cuando apuntes desde la app.</p>
      <ul class="cards import-names">
        {names.map((n) => {
          const d = decisions[n.key];
          const value = d == null ? '' : d.ignore ? SKIP : String(d.exerciseId);
          const extra = d && !d.ignore && !n.suggestions.some((s) => s.exerciseId === d.exerciseId);
          return (
            <li class={`card${d == null ? ' pending' : ''}`} key={n.key}>
              <div>
                <strong>{n.text}</strong>{n.routine && <span class="tag">{n.routine}</span>}
                <small> ×{n.count}</small>
              </div>
              <small class="hint">{n.example}</small>
              <select value={value} onChange={(e) => onChoose(n, e.currentTarget.value)}
                aria-label={`Ejercicio para ${n.text}`}>
                <option value="">— Elige —</option>
                {n.suggestions.map((s) => (
                  <option key={s.exerciseId} value={String(s.exerciseId)}>
                    {s.name}{s.score < 1 ? ` (${Math.round(s.score * 100)} %)` : ''}
                  </option>
                ))}
                {extra && <option value={String(d.exerciseId)}>{d.name}</option>}
                <option value={PICK}>Buscar otro…</option>
                <option value={SKIP}>No importar</option>
              </select>
            </li>
          );
        })}
      </ul>

      <h3>Entrenos</h3>
      <ul class="cards">
        {preview.sessions.map((s) => (
          <li class="card" key={`${s.date}|${s.routine ?? ''}`}>
            <details>
              <summary>
                <strong>{formatDay(localDate(s.date))}</strong> {s.label && <span class="tag">{s.label}</span>}
                {s.yearGuessed && <small> · año deducido</small>}
                {s.exists && <span class="badge">ya importado</span>}
              </summary>
              <ul class="history-exercises">
                {s.exercises.map((e, i) => {
                  const d = decisions[e.key];
                  const name = d == null ? `${e.text} (sin decidir)` : d.ignore ? `${e.text} (no se importa)`
                    : d.name ?? byKey[e.key]?.text;
                  return (
                    <li key={i} class={d == null || d.ignore || !e.sets.length ? 'muted' : ''}>
                      <strong>{name}</strong> <span>{e.sets.length ? summarizeSets(e.sets) : 'sin series completas'}</span>
                      {e.incomplete > 0 && <small> · {e.incomplete} sin repeticiones</small>}
                    </li>
                  );
                })}
              </ul>
              {s.notes.length > 0 && <p class="hint">{s.notes.join(' · ')}</p>}
            </details>
          </li>
        ))}
      </ul>

      {preview.warnings.length > 0 && (
        <details class="card">
          <summary>Avisos ({preview.warnings.length}): líneas que no se importan o no se entienden</summary>
          <ul class="import-warnings">
            {preview.warnings.map((w, i) => (
              <li key={i}><code>{w.text}</code> <small>{w.reason} · {w.origin}</small></li>
            ))}
          </ul>
        </details>
      )}

      {feedback}
      <div class="row">
        <button type="button" onClick={onBack} disabled={busy}>Volver</button>
        <button type="button" class="primary" onClick={onImport} disabled={busy || pending > 0 || !sum.sessions}>
          {busy ? 'Importando…' : pending > 0 ? `Faltan ${pending} por decidir` : 'Importar'}
        </button>
      </div>
    </div>
  );
}
