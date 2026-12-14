package com.npcterre.gymapp.notesimport;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.npcterre.gymapp.quicklog.ParsedSet;

/**
 * Lee notas de entreno en texto libre y arma sesiones con ejercicios y series
 * (port de {@code tools/import/gymimport/notes.py}; los dos se prueban con los mismos casos).
 *
 * <ul>
 *   <li>{@code # Empujes} (título de la nota) es la rutina: etiqueta de sus sesiones.</li>
 *   <li>Una cabecera de fecha abre una sesión ("23 septiembre", "12/3 Pecho"). Si en la
 *       misma línea hay un ejercicio ("19 noviembre abd 45/70/95-7"), se lee también.</li>
 *   <li>Una línea sólo con series continúa el ejercicio anterior o completa el nombre de
 *       la línea de arriba ("Press militar" y debajo "30-8/32,5-6").</li>
 *   <li>Texto sin series antes del primer ejercicio es la etiqueta o una nota de la sesión.</li>
 *   <li>Un bloque tras una línea en blanco que no empieza con fecha no se mezcla con la
 *       sesión anterior: se avisa y no se importa.</li>
 *   <li>Un fichero sin cabeceras usa la fecha de su nombre ("2023-03-12 pierna.txt").</li>
 * </ul>
 * Nada se descarta en silencio: lo que no se entiende va a los avisos.
 */
final class NotesReader {

    private static final int U = Pattern.UNICODE_CHARACTER_CLASS;
    private static final Pattern MARKDOWN_JUNK = Pattern.compile("^(?:\\|.*\\||!\\[.*\\]\\(.*\\)|[-=*_]{3,})$", U);
    private static final Pattern TITLE = Pattern.compile("^#{1,6}\\s+(.+?)\\s*#*$", U);
    private static final Pattern NO_CONTENT = Pattern.compile("^[^\\p{L}\\d]*$", U);
    private static final Pattern ONLY_WARMUP = Pattern.compile("^calen\\w*\\.?$", U | Pattern.CASE_INSENSITIVE);

    record Warning(String origin, String text, String reason) {
    }

    static final class ReadExercise {
        final String text;   // nombre tal y como se escribió (en minúsculas)
        String raw;          // línea(s) original(es)
        final String origin;
        final List<ParsedSet> sets;
        final int warmups;   // pesos sueltos antes de la primera serie (sin reps: no se importan)
        int incomplete;      // "60-": series sin repeticiones apuntadas
        final List<String> comments;

        ReadExercise(String text, String raw, String origin, List<ParsedSet> sets, int warmups, int incomplete,
                     List<String> comments) {
            this.text = text;
            this.raw = raw;
            this.origin = origin;
            this.sets = new ArrayList<>(sets);
            this.warmups = warmups;
            this.incomplete = incomplete;
            this.comments = new ArrayList<>(comments);
        }
    }

    static final class Session {
        final LocalDate date;
        String label;
        final String origin;
        final boolean yearGuessed;
        final List<ReadExercise> exercises = new ArrayList<>();
        final String routine;
        final List<String> notes = new ArrayList<>();

        Session(LocalDate date, String label, String origin, boolean yearGuessed, String routine) {
            this.date = date;
            this.label = label;
            this.origin = origin;
            this.yearGuessed = yearGuessed;
            this.routine = routine;
        }
    }

    record Result(List<Session> sessions, List<Warning> warnings, int lines) {
    }

    /** Una nota: nombre del fichero (o "notas" si se ha pegado) y su texto. */
    record Note(String name, String text) {
    }

    private record Key(LocalDate date, String routine) {
    }

    private final Integer defaultYear;
    private final Map<Key, Session> sessions = new LinkedHashMap<>();
    private final List<Warning> warnings = new ArrayList<>();
    private int lines;

    private NotesReader(Integer defaultYear) {
        this.defaultYear = defaultYear;
    }

    static Result read(List<Note> notes, Integer year) {
        NotesReader reader = new NotesReader(year);
        for (Note n : notes) {
            reader.new FileReader(n.name()).read(n.text());
        }
        return reader.result();
    }

    static Result read(String text, String name, Integer year) {
        return read(List.of(new Note(name, text)), year);
    }

    private Result result() {
        List<Session> sorted = new ArrayList<>(sessions.values());
        sorted.sort(Comparator.comparing((Session s) -> s.date)
                .thenComparing(s -> s.routine == null ? "" : s.routine));
        for (Session s : sorted) {
            if (s.exercises.isEmpty()) {
                warnings.add(new Warning(s.origin, s.date.toString(), "Sesión sin ejercicios: no se importa"));
            }
        }
        return new Result(sorted.stream().filter(s -> !s.exercises.isEmpty()).toList(), List.copyOf(warnings), lines);
    }

    /** Estado mientras se lee un fichero. */
    private final class FileReader {
        private final String name;
        private Integer year = defaultYear;
        private Integer previousMonth;
        private String routine;
        private Session session;
        private String pendingText;   // línea sólo con nombre, esperando sus series
        private String pendingOrigin;

        FileReader(String name) {
            this.name = name;
            NoteDates.Header h = NoteDates.detect(stem(name));
            if (h != null && h.year() != null) {
                session = session(LocalDate.of(h.year(), h.month(), h.day()), null, h.label(), name + " (nombre)", false);
                year = h.year();
                previousMonth = h.month();
            }
        }

        void read(String text) {
            boolean newBlock = false;
            String[] all = text.split("\\R", -1);
            for (int n = 0; n < all.length; n++) {
                String line = all[n].strip();
                if (n == 0 && line.startsWith("﻿")) {
                    line = line.substring(1).strip();
                }
                if (line.isEmpty()) {
                    newBlock = true;
                    continue;
                }
                if (MARKDOWN_JUNK.matcher(line).matches()) {
                    continue;
                }
                lines++;
                String origin = name + ":" + (n + 1);

                Matcher title = TITLE.matcher(line);
                if (title.matches()) {
                    routine = title.group(1);
                    continue;
                }

                NoteDates.Header h = NoteDates.detect(line);
                if (h != null) {
                    releasePending();
                    newBlock = false;
                    NoteDates.Resolved date;
                    try {
                        date = NoteDates.resolve(h, year, previousMonth);
                    } catch (IllegalArgumentException e) {
                        warnings.add(new Warning(origin, line, e.getMessage()));
                        session = null;
                        continue;
                    }
                    year = date.date().getYear();
                    previousMonth = date.date().getMonthValue();
                    session = session(date.date(), routine, null, origin, date.yearGuessed());
                    for (String extra : new String[] {h.prefix(), h.label()}) {
                        if (extra == null || extra.isEmpty()) {
                            continue;
                        }
                        NoteDialect.Line parsed = NoteDialect.interpret(extra);
                        if (parsed.hasSets()) {
                            exercises(session, parsed, origin);
                        } else {
                            sessionNote(session, extra);
                        }
                    }
                    continue;
                }

                if (newBlock) {
                    newBlock = false;
                    if (session != null && !session.exercises.isEmpty()) {
                        releasePending();
                        session = null; // un bloque nuevo sin fecha no es parte de la sesión anterior
                    }
                }

                if (NO_CONTENT.matcher(line).matches()) {
                    continue; // "-", "...": nada que leer
                }
                // Notas en frases: el plan sólo aporta el nombre y el registro se traduce a series
                String proseComment = null;
                String plan = NoteProse.planName(line);
                String log = plan == null ? NoteProse.logText(line) : null;
                if (plan != null) {
                    line = plan;
                } else if (log != null && !NoteProse.translate(log).isEmpty()) {
                    proseComment = "Registro: " + log;
                    line = NoteProse.translate(log);
                }

                if (ONLY_WARMUP.matcher(line).matches() && session != null) {
                    session.notes.add(line);
                    continue;
                }

                NoteDialect.Line parsed = NoteDialect.interpret(line);
                if (!parsed.hasSets()) {
                    for (String w : parsed.warnings()) {
                        warnings.add(new Warning(origin, line, w));
                    }
                    if (!parsed.name().isEmpty()) {
                        releasePending();
                        pendingText = line;
                        pendingOrigin = origin;
                    } else if (!parsed.comments().isEmpty() && session != null) {
                        List<String> target = session.exercises.isEmpty()
                                ? session.notes : session.exercises.getLast().comments;
                        target.addAll(parsed.comments());
                    } else if (parsed.warnings().isEmpty()) {
                        warnings.add(new Warning(origin, line, "No se entiende la línea"));
                    }
                    continue;
                }

                if (session == null) {
                    releasePending();
                    warnings.add(new Warning(origin, line, "Sin fecha: no se importa"));
                    continue;
                }

                if (parsed.name().isEmpty() && pendingText != null) {
                    parsed = NoteDialect.interpret(pendingText + " " + line);
                    origin = pendingOrigin;
                    pendingText = null;
                    pendingOrigin = null;
                }

                releasePending();
                exercises(session, parsed, origin);
                if (proseComment != null && !session.exercises.isEmpty()) {
                    session.exercises.getLast().comments.add(proseComment);
                }
            }
            releasePending();
        }

        private void releasePending() {
            if (pendingText == null) {
                return;
            }
            String text = pendingText;
            String origin = pendingOrigin;
            pendingText = null;
            pendingOrigin = null;
            if (session != null && session.exercises.isEmpty()) {
                sessionNote(session, text);
            } else {
                String reason = session != null ? "Línea sin series: no se importa" : "Sin fecha: no se importa";
                warnings.add(new Warning(origin, text, reason));
            }
        }
    }

    private void exercises(Session session, NoteDialect.Line parsed, String origin) {
        for (String w : parsed.warnings()) {
            warnings.add(new Warning(origin, parsed.raw(), w));
        }
        for (NoteDialect.LineExercise e : parsed.exercises()) {
            if (!e.name.isEmpty()) {
                session.exercises.add(new ReadExercise(e.name, parsed.raw(), origin, e.sets, e.warmups.size(),
                        e.incomplete, e.comments));
            } else if (!session.exercises.isEmpty()) { // sólo series: más series del ejercicio anterior
                ReadExercise previous = session.exercises.getLast();
                previous.sets.addAll(e.sets);
                previous.incomplete += e.incomplete;
                previous.comments.addAll(e.comments);
                previous.raw += " / " + parsed.raw();
            } else {
                warnings.add(new Warning(origin, parsed.raw(), "Series sin ejercicio: no se importan"));
            }
        }
    }

    /** Texto sin series antes del primer ejercicio: etiqueta si aún no hay, si no nota. */
    private static void sessionNote(Session session, String text) {
        List<String> comments = NoteDialect.clean(text).comments();
        String base = text.replaceAll("\\([^)]*\\)?", " ");
        base = Pattern.compile("\\s+", U).matcher(base).replaceAll(" ");
        base = base.replaceAll("^[ )\\-:,.]+|[ )\\-:,.]+$", "");
        if (!base.isEmpty() && session.label == null) {
            session.label = base;
        } else if (!base.isEmpty()) {
            session.notes.add(base);
        }
        session.notes.addAll(comments);
    }

    private Session session(LocalDate date, String routine, String label, String origin, boolean guessed) {
        Key key = new Key(date, routine);
        Session s = sessions.get(key);
        if (s == null) {
            s = new Session(date, routine != null ? routine : label, origin, guessed, routine);
            sessions.put(key, s);
        } else if (label != null && !label.isEmpty() && (s.label == null || s.label.isEmpty())) {
            s.label = label;
        }
        return s;
    }

    /** Nombre sin carpeta ni extensión, como {@code Path.stem} de Python. */
    static String stem(String name) {
        String base = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        int dot = base.lastIndexOf('.');
        return dot > 0 ? base.substring(0, dot) : base;
    }
}
