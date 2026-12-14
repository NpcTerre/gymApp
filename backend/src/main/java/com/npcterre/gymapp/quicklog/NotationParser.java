package com.npcterre.gymapp.quicklog;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.npcterre.gymapp.workout.SetType;

/**
 * Traduce la notación rápida del bloc de notas a series estructuradas.
 *
 * <pre>
 * Press Plano Libre 40-10/50-8/45-8     peso-reps, separadas por / ; | o espacios
 * press banca 60x8 r2 / 62,5x6 rir1     "x" también vale; RIR con r2 o rir2; coma decimal
 * sentadilla c40-10 80-5x3              c (o w) = calentamiento; "x3" al final = 3 series iguales
 * remo barra 3x10@60                    series x reps @ peso
 * dominadas 10/8/7                      sólo reps = peso corporal
 * dominadas +10-6/+10-5                 lastre
 * curl z 30-10 rpe8                     RPE 8 = RIR 2
 * </pre>
 *
 * El parser no consulta la base de datos: separa nombre y series, y el
 * nombre se resuelve después contra el catálogo de alias.
 */
public final class NotationParser {

    private static final String NUM = "\\d+(?:\\.\\d+)?";
    private static final String EFFORT = "(?:(?:rir|r)(?<rir>" + NUM + ")|rpe(?<rpe>" + NUM + "))?";

    /** 40-10, 40x10, c40-10, +10-8, 80-5x3, 40-10r2 */
    private static final Pattern WEIGHT_REPS = Pattern.compile(
            "^(?<warm>[cw])?\\+?(?<w>" + NUM + ")(?:kg)?[-x](?<r>\\d+)(?:x(?<n>\\d+))?" + EFFORT + "$");
    /** 3x10@60 */
    private static final Pattern SETS_REPS_AT = Pattern.compile(
            "^(?<warm>[cw])?(?<n>\\d+)x(?<r>\\d+)@(?<w>" + NUM + ")(?:kg)?" + EFFORT + "$");
    /** 10 (sólo repeticiones) */
    private static final Pattern BARE_REPS = Pattern.compile(
            "^(?<warm>[cw])?(?<r>\\d+)" + EFFORT + "$");
    /** r2, rir2, rpe8 sueltos: se aplican a la serie anterior */
    private static final Pattern EFFORT_ONLY = Pattern.compile("^(?:(?:rir|r)(?<rir>" + NUM + ")|rpe(?<rpe>" + NUM + "))$");

    private static final int MAX_REPEAT = 20;

    public ParsedLine parse(String line) {
        String raw = line == null ? "" : line.strip();
        String normalized = normalize(raw);
        String[] tokens = normalized.isEmpty() ? new String[0] : normalized.split(" ");

        int firstSet = firstSetToken(tokens);
        String exerciseText = cleanName(String.join(" ", java.util.Arrays.copyOfRange(tokens, 0, firstSet)));

        List<ParsedSet> sets = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (int i = firstSet; i < tokens.length; i++) {
            String token = tokens[i];
            if (!parseToken(token, sets)) {
                warnings.add("No entiendo \"" + token + "\"");
            }
        }
        if (exerciseText.isEmpty()) {
            warnings.add("Falta el nombre del ejercicio");
        }
        if (sets.isEmpty()) {
            warnings.add("No hay ninguna serie");
        }
        return new ParsedLine(raw, exerciseText, List.copyOf(sets), List.copyOf(warnings));
    }

    /**
     * Pasa a minúsculas, une "60 x 8" en "60x8", "rir 2" en "rir2",
     * cambia la coma decimal por punto y convierte los separadores en espacios.
     */
    static String normalize(String raw) {
        String s = raw.toLowerCase(java.util.Locale.ROOT)
                .replace('×', 'x').replace('*', 'x')
                .replaceAll("(\\d),(\\d)", "$1.$2")
                .replaceAll("[/;|,]", " ")
                .replaceAll("(\\d)\\s*kg\\b", "$1kg")
                .replaceAll("(?<=\\d|kg)\\s*([x@-])\\s*", "$1")
                .replaceAll("\\b(rir|rpe|r)\\s+(\\d)", "$1$2")
                .replaceAll(":", " ");
        return s.replaceAll("\\s+", " ").strip();
    }

    /**
     * Índice del primer token que es una serie. Si la línea empieza por
     * números sueltos seguidos de series con peso ("prensa 45 100-10"),
     * esos números forman parte del nombre.
     */
    private static int firstSetToken(String[] tokens) {
        int first = tokens.length;
        for (int i = 0; i < tokens.length; i++) {
            if (isSet(tokens[i])) {
                first = i;
                break;
            }
        }
        int i = first;
        while (i < tokens.length && BARE_REPS.matcher(tokens[i]).matches()) {
            i++;
        }
        boolean weightedAfterBare = i > first && i < tokens.length
                && (WEIGHT_REPS.matcher(tokens[i]).matches() || SETS_REPS_AT.matcher(tokens[i]).matches());
        return weightedAfterBare && first > 0 ? i : first;
    }

    private static boolean isSet(String token) {
        return WEIGHT_REPS.matcher(token).matches()
                || SETS_REPS_AT.matcher(token).matches()
                || BARE_REPS.matcher(token).matches();
    }

    private static String cleanName(String name) {
        return name.replaceAll("^[\\s\\-]+|[\\s\\-]+$", "");
    }

    /**
     * Para el importador de notas ({@code notesimport}): interpreta un token
     * con peso ("60-8", "3x10@60", "100-5x3") con la misma gramática que la app.
     * Devuelve false (sin tocar {@code sets}) si no es una serie con peso válida.
     */
    public static boolean parseWeightedToken(String token, List<ParsedSet> sets) {
        boolean weighted = WEIGHT_REPS.matcher(token).matches() || SETS_REPS_AT.matcher(token).matches();
        try {
            return weighted && parseToken(token, sets);
        } catch (NumberFormatException e) { // "60-99999999999": fuera de rango, como reps > 100
            return false;
        }
    }

    /** RIR de un token suelto de esfuerzo ("r2", "rir1", "rpe8"), o null si el token no es eso. */
    public static BigDecimal effortOnlyRir(String token) {
        Matcher m = EFFORT_ONLY.matcher(token);
        return m.matches() ? rir(m) : null;
    }

    private static boolean parseToken(String token, List<ParsedSet> sets) {
        Matcher m;
        if ((m = EFFORT_ONLY.matcher(token)).matches()) {
            if (sets.isEmpty()) {
                return false;
            }
            ParsedSet last = sets.removeLast();
            sets.add(new ParsedSet(last.weightKg(), last.reps(), rir(m), last.type(), last.raw() + " " + token));
            return true;
        }
        if ((m = SETS_REPS_AT.matcher(token)).matches()) {
            return addSets(sets, m, new BigDecimal(m.group("w")), Integer.parseInt(m.group("n")), token);
        }
        if ((m = WEIGHT_REPS.matcher(token)).matches()) {
            int times = m.group("n") == null ? 1 : Integer.parseInt(m.group("n"));
            return addSets(sets, m, new BigDecimal(m.group("w")), times, token);
        }
        if ((m = BARE_REPS.matcher(token)).matches()) {
            return addSets(sets, m, BigDecimal.ZERO, 1, token);
        }
        return false;
    }

    private static boolean addSets(List<ParsedSet> sets, Matcher m, BigDecimal weight, int times, String token) {
        int reps = Integer.parseInt(m.group("r"));
        if (reps < 1 || reps > 100 || times < 1 || times > MAX_REPEAT) {
            return false;
        }
        SetType type = m.group("warm") != null ? SetType.calentamiento : SetType.efectiva;
        for (int i = 0; i < times; i++) {
            sets.add(new ParsedSet(weight, reps, rir(m), type, token));
        }
        return true;
    }

    private static BigDecimal rir(Matcher m) {
        if (m.group("rir") != null) {
            return new BigDecimal(m.group("rir"));
        }
        if (m.group("rpe") != null) {
            BigDecimal rir = BigDecimal.TEN.subtract(new BigDecimal(m.group("rpe")));
            return rir.signum() < 0 ? BigDecimal.ZERO : rir;
        }
        return null;
    }
}
