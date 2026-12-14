package com.npcterre.gymapp.notesimport;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Notas escritas en frases en vez de en notación (sólo en Java: el importador
 * de Python no lo necesitaba). Por ejemplo, las de una rutina con plan y registro:
 *
 * <pre>
 * Press Plano (Banca o Mancuernas): 3 series x 6-10 reps.         plan: sólo cuenta el nombre
 * - Registro: primera serie 12 reps con 35kg, segunda serie 10 reps con 40kg
 * - Registro: 30 kg y 10reps en las tres series                    -> 30-10/30-10/30-10
 * - Registro: 12'5kg por brazo, las 3 series a 10 reps             -> 12.5-10 x3
 * - Registro: 18 kg. Primera serie 15reps, segunda serie 12        -> 18-15/18-12
 * - Registro: 14kg primera serie                                   -> serie sin repeticiones (no se importa)
 * </pre>
 *
 * El registro se traduce a la notación de siempre ({@code 35-12/40-10}) y el
 * resto lo lee {@link NoteDialect}. El peso se mantiene hasta que se escribe
 * otro; lo que no está apuntado no se inventa.
 */
final class NoteProse {

    private static final int FLAGS = Pattern.UNICODE_CHARACTER_CLASS | Pattern.CASE_INSENSITIVE;
    private static final String NUM = "\\d+(?:[.,'’]\\d+)?";

    /** "Press Plano (Banca o Mancuernas): 3 series x 6-10 reps." */
    private static final Pattern PLAN = Pattern.compile(
            "^(?<name>[^:]*\\p{L}[^:]*?)\\s*:\\s*\\d+\\s*(?:series|serie|sets?)\\s*(?:x|×|de)\\s*\\d+"
                    + "(?:\\s*(?:-|–|a)\\s*\\d+)?\\s*(?:reps?|repeticiones)?\\s*\\.?$", FLAGS);
    /** "- Registro: ..." */
    private static final Pattern LOG = Pattern.compile("^[-•*·\\s]*(?:registro|hecho|realizado)\\s*:\\s*(?<rest>.*)$", FLAGS);

    private static final Pattern WEIGHT = Pattern.compile("(?<w>" + NUM + ")\\s*(?:kg|kilos?)\\b", FLAGS);
    private static final Pattern REPS = Pattern.compile("(?<r>\\d+)\\s*(?:reps?|repeticiones)\\b", FLAGS);
    private static final Pattern TIMES = Pattern.compile("(?<a>" + NUM + ")\\s*[x×]\\s*(?<b>\\d+)\\b", FLAGS);
    private static final Pattern ORDINAL = Pattern.compile(
            "\\b(?:primera|1ª|1a|segunda|2ª|2a|tercera|3ª|3a|cuarta|4ª|4a|quinta|5ª|5a|[uú]ltima)\\s+serie\\b", FLAGS);
    private static final Pattern COUNT = Pattern.compile(
            "\\b(?:en\\s+)?(?:las|los)\\s+(?<n>\\d+|dos|tres|cuatro|cinco|seis)\\s+series\\b", FLAGS);
    private static final Pattern BARE = Pattern.compile("(?<![\\d.,'’])(?<r>\\d+)(?![\\d.,'’]|\\s*(?:kg|kilos?)\\b)", FLAGS);
    private static final Map<String, Integer> WORDS = Map.of("dos", 2, "tres", 3, "cuatro", 4, "cinco", 5, "seis", 6);

    private NoteProse() {
    }

    /** Nombre del ejercicio si la línea es sólo el plan ("Facepull: 3 series x 12-15 reps."), o null. */
    static String planName(String line) {
        Matcher m = PLAN.matcher(line.strip());
        return m.matches() ? m.group("name").strip() : null;
    }

    /** Texto del registro ("- Registro: 30 kg y 10 reps") o null si la línea no es un registro. */
    static String logText(String line) {
        Matcher m = LOG.matcher(line.strip());
        return m.matches() ? m.group("rest").strip() : null;
    }

    /**
     * Traduce un registro en frases a la notación de las notas: "35-12/40-10/40-8".
     * Una serie nombrada sin repeticiones sale como "14-" (incompleta). Devuelve
     * "" si no hay ningún número que leer.
     */
    static String translate(String text) {
        String s = text.toLowerCase(Locale.ROOT).replaceAll("(\\d)\\s*[,'’](\\d)", "$1.$2");
        BigDecimal weight = BigDecimal.ZERO;
        List<String> out = new ArrayList<>();
        // Trozos separados por comas, punto y coma o puntos que no son decimales
        for (String segment : s.split("[,;]|\\.(?!\\d)")) {
            int count = 1;
            Matcher c = COUNT.matcher(segment);
            if (c.find()) {
                String n = c.group("n");
                count = WORDS.getOrDefault(n, n.chars().allMatch(Character::isDigit) ? Integer.parseInt(n) : 1);
                segment = segment.substring(0, c.start()) + " " + segment.substring(c.end());
            }
            int ordinals = 0;
            Matcher o = ORDINAL.matcher(segment);
            while (o.find()) {
                ordinals++;
            }
            segment = ORDINAL.matcher(segment).replaceAll(" ");

            // Pesos y repeticiones en el orden en que aparecen
            List<int[]> events = new ArrayList<>(); // {posición, tipo 0=peso 1=reps, índice}
            List<BigDecimal> weights = new ArrayList<>();
            List<Integer> reps = new ArrayList<>();
            Matcher t = TIMES.matcher(segment);
            boolean hasKg = WEIGHT.matcher(segment).find();
            StringBuilder rest = new StringBuilder();
            int last = 0;
            while (t.find()) { // "3x10" (series x reps) si ya hay un peso en kg; si no "30x10" (peso x reps)
                BigDecimal a = new BigDecimal(t.group("a").replaceAll("[,'’]", "."));
                int b = Integer.parseInt(t.group("b"));
                if (hasKg && a.compareTo(BigDecimal.TEN) <= 0 && a.scale() <= 0) {
                    count = a.intValue();
                    events.add(new int[] {t.start(), 1, reps.size()});
                    reps.add(b);
                } else {
                    events.add(new int[] {t.start(), 0, weights.size()});
                    weights.add(a);
                    events.add(new int[] {t.start() + 1, 1, reps.size()});
                    reps.add(b);
                }
                rest.append(segment, last, t.start()).append(" ".repeat(t.end() - t.start()));
                last = t.end();
            }
            segment = rest.append(segment.substring(last)).toString();
            Matcher w = WEIGHT.matcher(segment);
            while (w.find()) {
                events.add(new int[] {w.start(), 0, weights.size()});
                weights.add(new BigDecimal(w.group("w")));
            }
            Matcher r = REPS.matcher(segment);
            boolean explicitReps = false;
            while (r.find()) {
                explicitReps = true;
                events.add(new int[] {r.start(), 1, reps.size()});
                reps.add(Integer.parseInt(r.group("r")));
            }
            // "segunda serie 12": número suelto tras nombrar la serie = repeticiones
            if (!explicitReps && reps.isEmpty() && ordinals > 0) {
                Matcher b = BARE.matcher(WEIGHT.matcher(segment).replaceAll(" "));
                while (b.find()) {
                    events.add(new int[] {b.start(), 1, reps.size()});
                    reps.add(Integer.parseInt(b.group("r")));
                }
            }
            events.sort((x, y) -> Integer.compare(x[0], y[0]));

            // Cada serie lleva el peso escrito antes en el mismo trozo; si no hay, el de
            // después ("12 reps con 35kg"); si tampoco, el último que se apuntó.
            int sets = 0;
            BigDecimal carried = weight;
            BigDecimal current = null;
            for (int k = 0; k < events.size(); k++) {
                int[] e = events.get(k);
                if (e[1] == 0) {
                    current = weights.get(e[2]);
                    continue;
                }
                BigDecimal kg = current;
                for (int j = k + 1; kg == null && j < events.size(); j++) {
                    if (events.get(j)[1] == 0) {
                        kg = weights.get(events.get(j)[2]);
                    }
                }
                kg = kg == null ? carried : kg;
                int times = reps.size() == 1 ? Math.min(Math.max(count, 1), 20) : 1;
                for (int i = 0; i < times; i++) {
                    out.add(kg.stripTrailingZeros().toPlainString() + "-" + reps.get(e[2]));
                }
                sets++;
            }
            if (!weights.isEmpty()) {
                weight = current != null ? current : weights.getLast();
            }
            for (int i = sets; i < ordinals; i++) { // serie nombrada sin repeticiones
                out.add(weight.stripTrailingZeros().toPlainString() + "-");
            }
        }
        return String.join("/", out);
    }
}
