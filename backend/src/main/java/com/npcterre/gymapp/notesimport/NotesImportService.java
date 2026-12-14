package com.npcterre.gymapp.notesimport;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.npcterre.gymapp.catalog.ExerciseMatch;
import com.npcterre.gymapp.catalog.ExerciseSearchService;
import com.npcterre.gymapp.config.OwnerProperties;
import com.npcterre.gymapp.quicklog.ParsedSet;
import com.npcterre.gymapp.workout.SessionDto;
import com.npcterre.gymapp.workout.SessionService;
import com.npcterre.gymapp.workout.WorkoutSession;
import com.npcterre.gymapp.workout.WorkoutSessionRepository;

/**
 * Importa notas antiguas desde la app, para cualquier cuenta: misma lectura que
 * el importador de línea de comandos ({@code tools/import}), con vista previa y
 * con los nombres asignados en pantalla en vez de en {@code nombres.csv}.
 *
 * <p>La importación no guarda nada en el servidor entre la vista previa y la
 * confirmación: al confirmar se vuelven a leer las mismas notas con las
 * decisiones del usuario. Los ids se derivan de la fecha y la rutina (UUID v5),
 * así que importar dos veces las mismas notas sustituye las sesiones en vez de duplicarlas.
 */
@Service
public class NotesImportService {

    /** Mismo espacio de ids y misma marca que {@code tools/import/gymimport/loader.py}. */
    static final UUID ID_SPACE = UUID.fromString("6a1d0c2e-3f4b-5a6c-8d7e-9f0a1b2c3d4e");
    static final String MARK = "Importada de las notas antiguas";
    static final int MAX_EXERCISES = 40;
    static final int MAX_SETS = 30;
    static final int MAX_SESSIONS = 1000;
    private static final BigDecimal MAX_WEIGHT = BigDecimal.valueOf(1000);
    private static final BigDecimal MAX_RIR = BigDecimal.TEN;
    private static final LocalTime DEFAULT_HOUR = LocalTime.of(19, 0);

    private final ExerciseSearchService search;
    private final SessionService sessions;
    private final WorkoutSessionRepository sessionRepository;
    private final OwnerProperties owner;

    NotesImportService(ExerciseSearchService search, SessionService sessions,
                       WorkoutSessionRepository sessionRepository, OwnerProperties owner) {
        this.search = search;
        this.sessions = sessions;
        this.sessionRepository = sessionRepository;
        this.owner = owner;
    }

    // --- API -------------------------------------------------------------------

    public record NoteFile(String name, String text) {
    }

    public record PreviewSet(BigDecimal weightKg, int reps, BigDecimal rir, String setType, String raw) {
    }

    public record PreviewExercise(String key, String text, String raw, String origin, List<PreviewSet> sets,
                                  int warmups, int incomplete, List<String> comments) {
    }

    public record PreviewSession(LocalDate date, String label, String routine, boolean yearGuessed, String origin,
                                 List<String> notes, List<PreviewExercise> exercises, boolean exists) {
    }

    public record Suggestion(long exerciseId, String name, double score) {
    }

    /** Una forma de escribir un ejercicio (dentro de una rutina), con sugerencias del catálogo. */
    public record Name(String key, String routine, String text, int count, LocalDate firstDate, LocalDate lastDate,
                       String example, List<Suggestion> suggestions, Long exerciseId) {
    }

    public record Warning(String origin, String text, String reason) {
    }

    public record Preview(List<PreviewSession> sessions, List<Name> names, List<Warning> warnings, int lines,
                          boolean needsYear, int existing) {
    }

    /** Decisión sobre un nombre: un ejercicio del catálogo, o {@code ignore} para no importarlo. */
    public record Decision(String key, Long exerciseId, boolean ignore) {
    }

    public record Result(int sessions, int exercises, int sets, int replaced, int ignored, int pending,
                         List<String> learnedAliases, List<String> warnings) {
    }

    @Transactional(readOnly = true)
    public Preview preview(UUID userId, List<NoteFile> notes, Integer year) {
        NotesReader.Result read = read(notes, year);
        Map<String, NameStats> stats = names(read.sessions());

        List<Name> names = new ArrayList<>();
        for (NameStats n : stats.values()) {
            List<Suggestion> suggestions = search.search(userId, n.text, 3).stream()
                    .map(m -> new Suggestion(m.exerciseId(), m.name(), Math.round(m.score() * 100) / 100.0))
                    .toList();
            Long auto = !suggestions.isEmpty() && suggestions.getFirst().score() >= 1
                    ? suggestions.getFirst().exerciseId() : null;
            names.add(new Name(n.key, n.routine, n.text, n.count, n.first, n.last, truncate(n.example, 120),
                    suggestions, auto));
        }
        // Primero lo pendiente y lo más frecuente: es lo que más merece la pena revisar.
        names.sort(Comparator.comparing((Name n) -> n.exerciseId() != null)
                .thenComparing(Comparator.comparingInt(Name::count).reversed())
                .thenComparing(n -> Objects.toString(n.routine(), ""))
                .thenComparing(Name::text));

        Set<UUID> existing = existingIds(userId, read.sessions());
        List<PreviewSession> out = read.sessions().stream().map(s -> new PreviewSession(s.date, s.label, s.routine,
                s.yearGuessed, s.origin, List.copyOf(s.notes),
                s.exercises.stream().map(e -> new PreviewExercise(key(s.routine, e.text), e.text, e.raw, e.origin,
                        e.sets.stream().map(p -> new PreviewSet(p.weightKg(), p.reps(), p.rir(), p.type().name(), p.raw()))
                                .toList(),
                        e.warmups, e.incomplete, List.copyOf(e.comments))).toList(),
                existing.contains(sessionId(userId, s.date, s.routine)))).toList();
        boolean needsYear = read.warnings().stream().anyMatch(w -> w.reason().startsWith("Fecha sin año"));
        return new Preview(out, names, warnings(read), read.lines(), needsYear, existing.size());
    }

    @Transactional
    public Result commit(UUID userId, List<NoteFile> notes, Integer year, List<Decision> decisions, ZoneId zone) {
        NotesReader.Result read = read(notes, year);
        Map<String, Decision> byKey = new HashMap<>();
        for (Decision d : decisions) {
            byKey.put(d.key(), d);
        }
        List<String> warnings = new ArrayList<>();
        int ignored = 0;
        int pending = 0;
        int setCount = 0;
        int exerciseCount = 0;
        List<SessionDto> toSave = new ArrayList<>();
        for (NotesReader.Session s : read.sessions()) {
            UUID sid = sessionId(userId, s.date, s.routine);
            List<SessionDto.ExerciseEntry> entries = new ArrayList<>();
            for (NotesReader.ReadExercise e : s.exercises) {
                Decision d = byKey.get(key(s.routine, e.text));
                if (d != null && d.ignore()) {
                    ignored++;
                    continue;
                }
                if (d == null || d.exerciseId() == null) {
                    pending++;
                    continue;
                }
                if (entries.size() >= MAX_EXERCISES) {
                    warnings.add(s.date + ": más de " + MAX_EXERCISES + " ejercicios, sólo se importan " + MAX_EXERCISES);
                    break;
                }
                List<SessionDto.SetEntry> sets = new ArrayList<>();
                UUID eid = uuid5(sid, "ejercicio:" + entries.size());
                for (ParsedSet p : e.sets) {
                    if (p.weightKg().compareTo(MAX_WEIGHT) > 0) {
                        warnings.add(e.origin + ": \"" + p.raw() + "\" pesa más de 1000 kg, se omite");
                        continue;
                    }
                    BigDecimal rir = p.rir();
                    if (rir != null && rir.compareTo(MAX_RIR) > 0) {
                        warnings.add(e.origin + ": RIR " + rir + " fuera de rango en \"" + p.raw() + "\", se deja vacío");
                        rir = null;
                    }
                    if (sets.size() >= MAX_SETS) {
                        warnings.add(e.origin + ": más de " + MAX_SETS + " series, sólo se importan " + MAX_SETS);
                        break;
                    }
                    sets.add(new SessionDto.SetEntry(uuid5(eid, "serie:" + sets.size()), p.type(), p.weightKg(),
                            p.reps(), rir, truncate(p.raw(), 200), null));
                }
                if (sets.isEmpty()) {
                    continue;
                }
                entries.add(new SessionDto.ExerciseEntry(eid, d.exerciseId(), null, truncate(exerciseNotes(e), 500),
                        sets));
                setCount += sets.size();
            }
            if (entries.isEmpty()) {
                continue;
            }
            exerciseCount += entries.size();
            List<String> notesParts = new ArrayList<>();
            notesParts.add(MARK + " (" + s.origin + ")");
            notesParts.addAll(s.notes);
            toSave.add(new SessionDto(sid, truncate(s.label == null ? "Importada" : s.label, 60),
                    s.date.atTime(DEFAULT_HOUR).atZone(zone).toInstant(), null, null,
                    truncate(String.join(" · ", notesParts), 2000), entries));
        }
        if (toSave.size() > MAX_SESSIONS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Son " + toSave.size() + " sesiones; impórtalas en partes de "
                    + MAX_SESSIONS + " como mucho");
        }

        Set<UUID> existing = existingIds(userId, read.sessions());
        int replaced = 0;
        for (SessionDto dto : toSave) {
            sessions.save(userId, dto); // valida que los ejercicios existen y son visibles
            if (existing.contains(dto.id())) {
                replaced++;
            }
        }
        List<String> learned = learnAliases(userId, read.sessions(), byKey);
        return new Result(toSave.size(), exerciseCount, setCount, replaced, ignored, pending, learned, warnings);
    }

    /** Borra las sesiones que creó una importación (de la app o del importador de Python) y nada más. */
    @Transactional
    public int undo(UUID userId) {
        List<WorkoutSession> imported = sessionRepository.findByUserIdAndNotesStartingWith(userId, MARK).stream()
                .filter(s -> s.getId().version() == 5)
                .toList();
        sessionRepository.deleteAll(imported);
        return imported.size();
    }

    @Transactional(readOnly = true)
    public int countImported(UUID userId) {
        return (int) sessionRepository.findByUserIdAndNotesStartingWith(userId, MARK).stream()
                .filter(s -> s.getId().version() == 5)
                .count();
    }

    // --- Detalles ----------------------------------------------------------------

    private static NotesReader.Result read(List<NoteFile> notes, Integer year) {
        return NotesReader.read(notes.stream()
                .map(n -> new NotesReader.Note(n.name() == null || n.name().isBlank() ? "notas" : n.name().strip(),
                        n.text() == null ? "" : n.text()))
                .toList(), year);
    }

    private static List<Warning> warnings(NotesReader.Result read) {
        return read.warnings().stream().map(w -> new Warning(w.origin(), w.text(), w.reason())).toList();
    }

    private static final class NameStats {
        String key;
        String routine;
        Map<String, Integer> spellings = new LinkedHashMap<>();
        String text;
        int count;
        LocalDate first;
        LocalDate last;
        String example;
    }

    private static Map<String, NameStats> names(List<NotesReader.Session> sessions) {
        Map<String, NameStats> out = new LinkedHashMap<>();
        for (NotesReader.Session s : sessions) {
            for (NotesReader.ReadExercise e : s.exercises) {
                String k = key(s.routine, e.text);
                NameStats n = out.computeIfAbsent(k, x -> {
                    NameStats ns = new NameStats();
                    ns.key = x;
                    ns.routine = s.routine;
                    ns.example = e.raw;
                    return ns;
                });
                n.spellings.merge(e.text, 1, Integer::sum);
                n.count++;
                n.first = n.first == null || s.date.isBefore(n.first) ? s.date : n.first;
                n.last = n.last == null || s.date.isAfter(n.last) ? s.date : n.last;
            }
        }
        for (NameStats n : out.values()) { // la forma más repetida (la primera si empatan)
            n.text = n.spellings.entrySet().stream()
                    .max(Comparator.comparingInt(Map.Entry<String, Integer>::getValue)) // maxBy se queda con el primero
                    .map(Map.Entry::getKey).orElseThrow();
        }
        return out;
    }

    /**
     * Un nombre asignado a mano se aprende como alias del usuario sólo si significa
     * lo mismo en todas las rutinas (si no, sería ambiguo al escribir en la app) y
     * si no era ya una coincidencia exacta.
     */
    private List<String> learnAliases(UUID userId, List<NotesReader.Session> read, Map<String, Decision> byKey) {
        Map<String, Set<Long>> targets = new LinkedHashMap<>();
        Map<String, String> spelling = new HashMap<>();
        for (NameStats n : names(read).values()) {
            Decision d = byKey.get(n.key);
            Long target = d == null || d.ignore() ? null : d.exerciseId();
            String norm = normalize(n.text);
            targets.computeIfAbsent(norm, x -> new HashSet<>()).add(target == null ? -1L : target);
            spelling.putIfAbsent(norm, n.text);
        }
        List<String> learned = new ArrayList<>();
        for (Map.Entry<String, Set<Long>> t : targets.entrySet()) {
            if (t.getValue().size() != 1 || t.getValue().contains(-1L) || t.getKey().isEmpty()) {
                continue;
            }
            long exerciseId = t.getValue().iterator().next();
            String text = truncate(spelling.get(t.getKey()), 80);
            boolean alreadyExact = search.findExact(userId, text).map(ExerciseMatch::exerciseId)
                    .filter(id -> id == exerciseId).isPresent();
            if (!alreadyExact) {
                search.learnAlias(userId, exerciseId, text, "aprendido");
                learned.add(text);
            }
        }
        return learned;
    }

    private Set<UUID> existingIds(UUID userId, List<NotesReader.Session> read) {
        List<UUID> ids = read.stream().map(s -> sessionId(userId, s.date, s.routine)).toList();
        Set<UUID> found = new HashSet<>();
        for (int i = 0; i < ids.size(); i += 500) {
            sessionRepository.findByUserIdAndIdIn(userId, ids.subList(i, Math.min(ids.size(), i + 500)))
                    .forEach(s -> found.add(s.getId()));
        }
        return found;
    }

    private static String exerciseNotes(NotesReader.ReadExercise e) {
        List<String> parts = new ArrayList<>();
        parts.add(e.raw);
        parts.addAll(e.comments);
        if (e.warmups > 0) {
            parts.add(e.warmups + " series de calentamiento sin repeticiones apuntadas");
        }
        if (e.incomplete > 0) {
            parts.add(e.incomplete + " series sin repeticiones apuntadas");
        }
        return String.join(" · ", parts);
    }

    /**
     * Mismo día y misma rutina, mismo id. El propietario usa los mismos ids que
     * el importador de Python (así una importación sustituye a la otra); el resto
     * de cuentas lleva su id en la clave, porque los ids de sesión son globales.
     */
    UUID sessionId(UUID userId, LocalDate date, String routine) {
        String scope = owner.id().equals(userId) ? "" : userId + ":";
        String key = "sesion:" + scope + date + (routine == null ? "" : ":" + normalize(routine));
        return uuid5(ID_SPACE, key);
    }

    /** Clave de un nombre dentro de su rutina: "multi" puede ser otro ejercicio en otra rutina. */
    static String key(String routine, String text) {
        return normalize(routine == null ? "" : routine) + "|" + normalize(text);
    }

    /** Igual que {@code normalizar} de Python y {@code gym_normalize} de la base de datos. */
    static String normalize(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        return s.replaceAll("[^a-z0-9]+", " ").strip();
    }

    /** UUID versión 5 (SHA-1), como {@code uuid.uuid5} de Python. */
    static UUID uuid5(UUID namespace, String name) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] ns = new byte[16];
            for (int i = 0; i < 8; i++) {
                ns[i] = (byte) (namespace.getMostSignificantBits() >>> (8 * (7 - i)));
                ns[8 + i] = (byte) (namespace.getLeastSignificantBits() >>> (8 * (7 - i)));
            }
            sha1.update(ns);
            byte[] h = sha1.digest(name.getBytes(StandardCharsets.UTF_8));
            h[6] = (byte) ((h[6] & 0x0f) | 0x50);
            h[8] = (byte) ((h[8] & 0x3f) | 0x80);
            long msb = 0;
            long lsb = 0;
            for (int i = 0; i < 8; i++) {
                msb = (msb << 8) | (h[i] & 0xff);
                lsb = (lsb << 8) | (h[8 + i] & 0xff);
            }
            return new UUID(msb, lsb);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String truncate(String s, int max) {
        if (s == null || s.codePointCount(0, s.length()) <= max) {
            return s;
        }
        return s.substring(0, s.offsetByCodePoints(0, max));
    }
}
