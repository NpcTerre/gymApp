package com.npcterre.gymapp.notesimport;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.npcterre.gymapp.quicklog.NotationParser;
import com.npcterre.gymapp.quicklog.ParsedSet;
import com.npcterre.gymapp.workout.SetType;

/**
 * Notación de las notas antiguas, más libre que la de la app (port de
 * {@code tools/import/gymimport/dialecto.py}). Traduce lo que sólo aparece en
 * notas escritas deprisa y luego usa la misma gramática que la app
 * ({@link NotationParser}):
 *
 * <pre>
 * Multi 0/10/20/40-8/40-6          números sueltos antes de la primera serie = calentamiento (kg)
 * Aperturas 55-8’5/50-7-4p         ’ ' o , como decimal; "-4p" = 4 parciales
 * Laterales 40-12/40-9d25-8d       "d" = drop set: 40x9 y sin descanso 25x8
 * Femoral 60-8-45-7-30-7           cadena sin "d" = también drop set
 * Multi 40-5-3a/35-8-2ay           "-3a", "-2ay", "-4ayuda" = repeticiones con ayuda
 * Militar 20-10(me dolía el codo)  comentarios entre paréntesis -> notas
 * Por encima 50-12/50-10/50-       "50-" = serie sin repeticiones apuntadas (no se importa)
 * Katana20-10/20-8                 nombre y series pegados
 * Tríceps V Bi serie laterales 65-10 10-12/65-8 10-10   superserie: dos ejercicios
 * Jalón 80-9’5                     media repetición: cuenta 9
 * </pre>
 *
 * Parciales, ayudas y medias repeticiones no cambian las repeticiones
 * completas: se conservan en {@code rawInput}.
 */
final class NoteDialect {

    private static final int U = Pattern.UNICODE_CHARACTER_CLASS;
    private static final String NUM = "\\d+(?:\\.\\d+)?";
    private static final Pattern SET = Pattern.compile("(?<w>\\+?" + NUM + ")(?:kg)?-(?<r>" + NUM + ")", U);
    private static final Pattern CHAIN = Pattern.compile("-(?<w>" + NUM + ")-(?<r>\\d+)", U);
    private static final Pattern EXTRA = Pattern.compile("-(?<n>\\d+)(?<k>ayuda|atuda|ay|a|p|h|d)?(?![\\d.])", U);
    private static final Pattern DROP = Pattern.compile("d(?<w>" + NUM + ")-(?<r>" + NUM + ")", U);
    private static final Pattern MARK = Pattern.compile("dp?(?![\\d])|p(?![\\d])", U);
    private static final Pattern EFFORT = Pattern.compile("(?:rir|r)(?<rir>" + NUM + ")|rpe(?<rpe>" + NUM + ")", U);
    private static final Pattern INCOMPLETE = Pattern.compile("^\\+?" + NUM + "-$", U);
    private static final Pattern ONLY_NUMBER = Pattern.compile("^" + NUM + "$", U);
    private static final Pattern SUPERSET = Pattern.compile("^(?<a>.+?)\\s+bi(?:\\s+serie)?\\s+(?<b>.+)$", U);
    private static final Pattern WARMUP_IN_NAME = Pattern.compile("\\b(?:calentamiento|calentar|calen)\\b", U);
    private static final Pattern NUMERIC_TOKEN = Pattern.compile("^[cw+]?\\d", U);
    private static final Pattern WHITESPACE = Pattern.compile("\\s+", U);
    private static final BigDecimal MAX_WARMUP = BigDecimal.valueOf(1000);

    private NoteDialect() {
    }

    /** Un ejercicio de una línea. Los calentamientos son pesos sin repeticiones: no se importan. */
    static final class LineExercise {
        final String name;
        List<ParsedSet> sets = new ArrayList<>();
        List<BigDecimal> warmups = new ArrayList<>();
        int incomplete;
        List<String> comments = new ArrayList<>();

        LineExercise(String name) {
            this.name = name;
        }

        boolean hasSets() {
            return !sets.isEmpty() || !warmups.isEmpty() || incomplete > 0;
        }
    }

    record Line(String raw, List<LineExercise> exercises, List<String> comments, List<String> warnings) {

        String name() {
            return exercises.isEmpty() ? "" : exercises.getFirst().name;
        }

        boolean hasSets() {
            return exercises.stream().anyMatch(LineExercise::hasSets);
        }
    }

    record Cleaned(String text, List<String> comments) {
    }

    /** Quita comentarios entre paréntesis y unifica decimales y guiones. */
    static Cleaned clean(String text) {
        List<String> comments = new ArrayList<>();
        Matcher c = Pattern.compile("\\(([^()]*)\\)").matcher(text);
        while (c.find()) {
            String comment = c.group(1).strip();
            if (!comment.isEmpty()) {
                comments.add(comment);
            }
        }
        String s = text.replaceAll("\\([^()]*\\)", " ");
        Matcher open = Pattern.compile("\\(([^/]*)").matcher(s);
        if (open.find()) { // paréntesis sin cerrar: hasta la siguiente "/"
            if (!open.group(1).strip().isEmpty()) {
                comments.add(open.group(1).strip());
            }
            s = s.substring(0, open.start()) + " " + s.substring(open.end());
        }
        s = s.replace(")", " ").toLowerCase(Locale.ROOT);
        s = sub(s, "(\\d)\\s*[’'´`,](\\d)", "$1.$2");          // 27’5 -> 27.5
        s = sub(s, "(\\d)\\s*[–—~]\\s*", "$1-");                // 60–11, 100~10 -> 60-11
        s = sub(s, "(\\d)l(\\d)", "$1/$2");                     // 65-10l65-9: "l" por "/"
        s = sub(s, "([a-záéíóúüñ]{3,})(\\d+(?:\\.\\d+)?-\\d)", "$1 $2"); // katana25-6
        s = sub(s, "(\\d)\\s*kg\\b", "$1kg");
        s = sub(s, "\\b(rir|rpe|r)\\s+(\\d)", "$1$2");
        return new Cleaned(s, comments);
    }

    static Line interpret(String line) {
        String raw = line.strip();
        Cleaned cleaned = clean(raw);
        List<String> comments = cleaned.comments();
        String spaced = cleaned.text().replaceAll("[/;|]", " / ").replace(",", " ").strip();
        List<String> tokens = spaced.isEmpty() ? List.of() : Arrays.asList(WHITESPACE.split(spaced));

        int i = 0;
        while (i < tokens.size() && !isNumeric(tokens.get(i))) {
            i++;
        }
        String name = String.join(" ", tokens.subList(0, i).stream().filter(t -> !t.equals("/")).toList());
        name = sub(WARMUP_IN_NAME.matcher(name).replaceAll(" "), "^[\\s\\-:]+|[\\s\\-:.]+$", "");
        name = WHITESPACE.matcher(name).replaceAll(" ").strip();

        List<List<String>> groups = new ArrayList<>();
        groups.add(new ArrayList<>());
        List<String> words = new ArrayList<>();
        for (String t : tokens.subList(i, tokens.size())) {
            if (t.equals("/")) {
                groups.add(new ArrayList<>());
            } else if (isNumeric(t)) {
                groups.getLast().add(t);
            } else {
                words.add(t);
            }
        }
        groups.removeIf(List::isEmpty);
        if (!words.isEmpty()) {
            comments.add(String.join(" ", words));
        }

        List<String> warnings = new ArrayList<>();
        List<LineExercise> exercises;
        Matcher superset = SUPERSET.matcher(name);
        if (superset.matches() && !groups.isEmpty() && groups.stream().allMatch(g -> g.size() == 2)) {
            LineExercise a = new LineExercise(superset.group("a"));
            LineExercise b = new LineExercise(superset.group("b"));
            for (List<String> g : groups) {
                readTokens(List.of(g.get(0)), a, warnings);
                readTokens(List.of(g.get(1)), b, warnings);
            }
            exercises = List.of(a, b);
        } else if (Pattern.compile("^bi\\s+serie\\b", U).matcher(name).lookingAt()) {
            return new Line(raw, List.of(), comments,
                    List.of("Superserie sin el nombre del primer ejercicio: no se importa"));
        } else {
            LineExercise e = new LineExercise(name);
            readTokens(groups.stream().flatMap(List::stream).toList(), e, warnings);
            onlyReps(e);
            exercises = !name.isEmpty() || e.hasSets() ? List.of(e) : List.of();
        }
        for (LineExercise e : exercises) {
            e.comments = new ArrayList<>(comments);
        }
        return new Line(raw, exercises, comments, warnings);
    }

    /** Como en la app, "Dominadas 10/8/7" (sólo números) son repeticiones con el peso corporal. */
    private static void onlyReps(LineExercise e) {
        if (!e.sets.isEmpty() || e.incomplete > 0 || e.warmups.isEmpty()) {
            return;
        }
        boolean allReps = e.warmups.stream().allMatch(c -> c.stripTrailingZeros().scale() <= 0
                && c.compareTo(BigDecimal.ONE) >= 0 && c.compareTo(BigDecimal.valueOf(100)) <= 0);
        if (allReps) {
            e.sets = new ArrayList<>(e.warmups.stream()
                    .map(c -> new ParsedSet(BigDecimal.ZERO, c.intValue(), null, SetType.efectiva, c.toPlainString()))
                    .toList());
            e.warmups = new ArrayList<>();
        }
    }

    private static boolean isNumeric(String token) {
        return NUMERIC_TOKEN.matcher(token).lookingAt() || NotationParser.effortOnlyRir(token) != null;
    }

    private static void readTokens(List<String> tokens, LineExercise e, List<String> warnings) {
        for (String t : tokens) {
            BigDecimal effort = NotationParser.effortOnlyRir(t);
            if (effort != null) { // "r2" suelto: RIR de la serie anterior
                if (e.sets.isEmpty()) {
                    warnings.add("\"" + t + "\" sin serie a la que aplicarlo");
                    continue;
                }
                ParsedSet last = e.sets.removeLast();
                e.sets.add(new ParsedSet(last.weightKg(), last.reps(), effort, last.type(), last.raw() + " " + t));
                continue;
            }
            // 1) La gramática de la app tal cual (60x8, 3x10@60, 100-5x3, c40-10, r2...)
            List<ParsedSet> shared = new ArrayList<>();
            if (NotationParser.parseWeightedToken(t, shared)) {
                e.sets.addAll(shared);
                continue;
            }
            // 2) Número suelto: calentamiento antes de la primera serie, si no serie sin reps
            if (ONLY_NUMBER.matcher(t).matches()) {
                BigDecimal weight = new BigDecimal(t);
                if (!e.sets.isEmpty()) {
                    e.incomplete++;
                } else if (weight.compareTo(MAX_WARMUP) > 0) {
                    warnings.add("\"" + t + "\" no parece un peso (¿falta un guion?)");
                } else {
                    e.warmups.add(weight);
                }
                continue;
            }
            if (INCOMPLETE.matcher(t).matches()) {
                e.incomplete++;
                continue;
            }
            // 3) Series de las notas: 50-12-2p, 45-8d30-7d, 65-8-50-7, 85-9.5...
            List<ParsedSet> sets = new ArrayList<>();
            String rest = readSet(t, sets);
            e.sets.addAll(sets);
            if (!rest.isEmpty()) {
                warnings.add(sets.isEmpty() ? "No entiendo \"" + t + "\"" : "No entiendo \"" + rest + "\" en \"" + t + "\"");
            }
        }
    }

    /** Lee una serie con sus extras. Devuelve lo que no se ha entendido ("" si todo). */
    private static String readSet(String token, List<ParsedSet> out) {
        Matcher m = SET.matcher(token);
        if (!m.lookingAt()) {
            return token;
        }
        List<ParsedSet> sets = new ArrayList<>();
        sets.add(set(m.group("w"), m.group("r"), SetType.efectiva, m.group()));
        int pos = m.end();
        loop:
        while (pos < token.length()) {
            for (Pattern p : List.of(CHAIN, DROP, EXTRA, EFFORT, MARK)) {
                m = p.matcher(token).region(pos, token.length());
                if (!m.lookingAt()) {
                    continue;
                }
                if (p == CHAIN || p == DROP) {
                    sets.add(set(m.group("w"), m.group("r"), SetType.dropset, m.group().replaceAll("^[-d]+", "")));
                } else {
                    ParsedSet last = sets.removeLast();
                    BigDecimal rir = last.rir();
                    if (p == EFFORT) {
                        rir = m.group("rir") != null ? new BigDecimal(m.group("rir"))
                                : BigDecimal.TEN.subtract(new BigDecimal(m.group("rpe"))).max(BigDecimal.ZERO);
                    }
                    // parciales, ayudas y marcas sólo se anotan en el texto original
                    sets.add(new ParsedSet(last.weightKg(), last.reps(), rir, last.type(), last.raw() + m.group()));
                }
                pos = m.end();
                continue loop;
            }
            out.addAll(sets); // como el importador de Python: aquí no se filtran
            return token.substring(pos);
        }
        sets.stream().filter(s -> s.reps() >= 1).forEach(out::add);
        return "";
    }

    private static ParsedSet set(String weight, String reps, SetType type, String raw) {
        BigDecimal full = new BigDecimal(reps).setScale(0, RoundingMode.FLOOR); // 9’5 -> 9 completas
        String w = weight.startsWith("+") ? weight.substring(1) : weight;
        return new ParsedSet(new BigDecimal(w), full.min(BigDecimal.valueOf(100)).intValue(), null, type, raw);
    }

    private static String sub(String s, String regex, String replacement) {
        return Pattern.compile(regex, U).matcher(s).replaceAll(replacement);
    }
}
