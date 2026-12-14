package com.npcterre.gymapp.notesimport;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Detección de cabeceras de fecha en las notas (port de {@code tools/import/gymimport/dates.py}).
 *
 * <pre>
 * 12/03/2023    12-03-23    12.3.2023    12/3          2023-03-12
 * Lunes 12/3    lunes, 12 de marzo    12 marzo 2023    12 mar 23
 * --- 12/03/2023 Pecho y tríceps ---  (lo que sigue a la fecha es la etiqueta)
 * Pierna anterior 8 diciembre         (hasta 3 palabras antes, con el mes escrito entero)
 * 14 horas octubre                    (una palabra de relleno entre día y mes)
 * </pre>
 *
 * Para no confundir una fecha con series ("dominadas 10/8/7", "60-8"): la
 * fecha va al principio de la línea (salvo con el mes escrito entero), con
 * guion sólo se acepta si lleva año y lo que sigue no puede empezar por un número.
 */
final class NoteDates {

    static final Map<String, Integer> MONTHS = months();
    private static final int U = Pattern.UNICODE_CHARACTER_CLASS;

    private static final String DAYS =
            "(?:lunes|martes|miercoles|jueves|viernes|sabado|domingo|lun|mar|mie|jue|vie|sab|dom)\\.?";
    private static final String MONTH = MONTHS.keySet().stream()
            .sorted(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()))
            .collect(Collectors.joining("|"));
    private static final String END = "(?=$|[\\s:,)\\]\\-–—.])";
    private static final String FULL_MONTHS =
            "enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre";

    private static final Pattern ISO = Pattern.compile(
            "^(?<y>\\d{4})[-/.](?<m>\\d{1,2})[-/.](?<d>\\d{1,2})" + END, U);
    private static final Pattern NUMERIC = Pattern.compile(
            "^(?<d>\\d{1,2})(?<sep>[/.\\-])(?<m>\\d{1,2})(?:\\k<sep>(?<y>\\d{4}|\\d{2}))?" + END, U);
    private static final Pattern TEXT = Pattern.compile(
            "^(?<d>\\d{1,2})\\s*(?:de\\s+)?(?<mes>" + MONTH + ")\\.?(?:,?\\s*(?:de(?:l)?\\s+)?(?<y>\\d{4}|\\d{2}))?"
                    + END, U);
    private static final Pattern WITH_PREFIX = Pattern.compile(
            "^(?<pre>(?:[a-z]+\\s+){0,3}?)(?<d>\\d{1,2})\\s+(?:[a-z]+\\s+)?(?<mes>" + FULL_MONTHS + ")"
                    + "(?:,?\\s*(?:de(?:l)?\\s+)?(?<y>\\d{4}))?" + END, U);
    /**
     * Antes de la fecha: el día de la semana y, sólo en Java, "Día 1", "Sesión 3"...
     * ("Día 1 14/03/2026: Empuje"). El número sólo se salta si detrás viene otro.
     */
    private static final Pattern PREFIX = Pattern.compile("^[^\\w]*(?:" + DAYS + "[\\s,]*)?"
            + "(?:(?:dia|sesion|entreno|semana)\\b\\s*(?:\\d{1,2}\\s*[:.)\\-]?\\s+(?=\\d))?)?", U);
    private static final Pattern LEFTOVER = Pattern.compile("^[\\s:,.\\-–—)\\]]+|[\\s:,.\\-–—(\\[*=#]+$", U);
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private NoteDates() {
    }

    /**
     * Fecha de una cabecera. {@code year} es null si no se escribió;
     * {@code prefix} es el texto antes de la fecha ("Pierna anterior 8 diciembre").
     */
    record Header(int day, int month, Integer year, String label, String prefix) {
    }

    /** Fecha resuelta y si el año se ha deducido del contexto. */
    record Resolved(LocalDate date, boolean yearGuessed) {
    }

    static String stripAccents(String text) {
        return MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFKD)).replaceAll("");
    }

    /** Devuelve la fecha (y la etiqueta que la acompaña) si la línea es una cabecera. */
    static Header detect(String line) {
        String original = line.strip();
        String text = stripAccents(original).toLowerCase(Locale.ROOT);
        Matcher prefix = PREFIX.matcher(text);
        int start = prefix.lookingAt() ? prefix.end() : 0;
        String rest = text.substring(start);

        record Candidate(Pattern pattern, Matcher matcher, int start) {
        }
        List<Candidate> candidates = List.of(
                new Candidate(ISO, ISO.matcher(rest), start),
                new Candidate(NUMERIC, NUMERIC.matcher(rest), start),
                new Candidate(TEXT, TEXT.matcher(rest), start),
                new Candidate(WITH_PREFIX, WITH_PREFIX.matcher(text), 0));
        for (Candidate c : candidates) {
            Matcher m = c.matcher();
            if (!m.lookingAt()) {
                continue;
            }
            boolean named = c.pattern() == TEXT || c.pattern() == WITH_PREFIX;
            int month = named ? MONTHS.get(m.group("mes")) : Integer.parseInt(m.group("m"));
            int day = Integer.parseInt(m.group("d"));
            Integer year = year(m.group("y"));
            if (c.pattern() == NUMERIC && m.group("sep").equals("-") && year == null) {
                return null;
            }
            if (!valid(day, month, year)) {
                return null;
            }
            String after = LEFTOVER.matcher(cut(original, c.start() + m.end())).replaceAll("");
            if (!after.isEmpty() && Character.isDigit(after.codePointAt(0))) {
                return null;
            }
            String pre = null;
            if (c.pattern() == WITH_PREFIX && !m.group("pre").isBlank()) {
                int len = Math.min(m.group("pre").length(), original.length());
                pre = LEFTOVER.matcher(original.substring(0, len)).replaceAll("");
                pre = pre.isEmpty() ? null : pre;
            }
            return new Header(day, month, year, after.isEmpty() ? null : after, pre);
        }
        return null;
    }

    /**
     * Completa el año si falta. Si las notas van en orden y se pasa de
     * diciembre a enero (o al revés, con lo más nuevo arriba) sin año, se cambia de año.
     *
     * @throws IllegalArgumentException si no hay año y tampoco se sabe de antes
     */
    static Resolved resolve(Header h, Integer currentYear, Integer previousMonth) {
        if (h.year() != null) {
            return new Resolved(LocalDate.of(h.year(), h.month(), h.day()), false);
        }
        if (currentYear == null) {
            throw new IllegalArgumentException("Fecha sin año: indica el año de las primeras notas");
        }
        int year = currentYear;
        if (previousMonth != null) {
            if (previousMonth >= 10 && h.month() <= 3) {
                year++;
            } else if (previousMonth <= 3 && h.month() >= 10) {
                year--;
            }
        }
        return new Resolved(LocalDate.of(year, h.month(), h.day()), true);
    }

    private static Integer year(String text) {
        if (text == null) {
            return null;
        }
        int value = Integer.parseInt(text);
        return value < 100 ? value + 2000 : value;
    }

    private static boolean valid(int day, int month, Integer year) {
        try {
            LocalDate.of(year == null ? 2000 : year, month, day); // 2000 es bisiesto: acepta el 29/2 sin año
            return year == null || (year >= 2000 && year <= 2100);
        } catch (DateTimeException e) {
            return false;
        }
    }

    /** Corta el texto original en la posición equivalente a la del texto sin tildes. */
    private static String cut(String original, int normalizedPosition) {
        int count = 0;
        for (int i = 0; i < original.length(); ) {
            if (count >= normalizedPosition) {
                return original.substring(i);
            }
            int cp = original.codePointAt(i);
            count += stripAccents(new String(Character.toChars(cp))).toLowerCase(Locale.ROOT).length();
            i += Character.charCount(cp);
        }
        return "";
    }

    private static Map<String, Integer> months() {
        Map<String, Integer> m = new LinkedHashMap<>();
        Object[] pairs = {"enero", 1, "ene", 1, "febrero", 2, "feb", 2, "marzo", 3, "mar", 3,
            "abril", 4, "abr", 4, "mayo", 5, "may", 5, "junio", 6, "jun", 6,
            "julio", 7, "jul", 7, "agosto", 8, "ago", 8, "septiembre", 9, "setiembre", 9,
            "sept", 9, "sep", 9, "set", 9, "octubre", 10, "oct", 10, "noviembre", 11,
            "nov", 11, "diciembre", 12, "dic", 12};
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((String) pairs[i], (Integer) pairs[i + 1]);
        }
        return Map.copyOf(m);
    }
}
