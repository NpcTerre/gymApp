package com.npcterre.gymapp.training;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.npcterre.gymapp.training.TrainingGoal.RepRange;

/**
 * Reglas de sugerencia de carga para la próxima sesión de un ejercicio. Sin
 * Spring ni base de datos: recibe el historial y devuelve una sugerencia, así
 * que cada regla se prueba con un test unitario.
 *
 * <p>Orden en que se aplican (gana la primera que encaja):
 * <ol>
 *   <li><b>Retomar.</b> Si hace más de 4 semanas que no se hace, se vuelve con
 *       un porcentaje del último peso (90 % hasta 3 meses, 80 % hasta 6 y 60 %
 *       si es más), y un 10 % menos si el ejercicio carga una zona delicada.</li>
 *   <li><b>Caída de rendimiento.</b> Si el 1RM estimado de las dos últimas
 *       sesiones está más de un 5 % por debajo del mejor de las cuatro
 *       anteriores, descarga del 10 %.</li>
 *   <li><b>Por debajo del rango.</b> Si no se llega al mínimo de repeticiones
 *       con el peso de trabajo: la primera vez se repite el peso; dos sesiones
 *       seguidas, se baja un escalón (un incremento).</li>
 *   <li><b>Doble progresión.</b> Si todas las series con el peso de trabajo
 *       llegan a la parte alta del rango con RIR ≥ 2, se sube un incremento y
 *       se vuelve al mínimo del rango. Sin RIR apuntado vale la doble
 *       progresión clásica (llegar arriba basta), con confianza media. Si se
 *       llegó pero con RIR &lt; 2, se consolida el peso.</li>
 *   <li><b>Dentro del rango.</b> Mismo peso, una repetición más.</li>
 * </ol>
 *
 * <p>En los ejercicios asistidos (dominadas asistidas, curl nórdico) el peso
 * es ayuda: progresar es quitar kilos y, al llegar a 0, sumar repeticiones.
 *
 * <p>Tras un parón sólo cuentan las sesiones posteriores: los pesos de antes
 * no se usan para progresar, sólo como techo de la <b>recalibración</b>.
 * Mientras se esté por debajo del 90 % del último peso de antes del parón y
 * las series salgan holgadas (RIR ≥ 3), se sube más deprisa (un 10 %, o un
 * 5 % en zonas delicadas) sin pasar de ese peso.
 */
public final class LoadProgression {

    /** Días sin hacer el ejercicio a partir de los cuales se considera un parón. */
    static final int GAP_DAYS = 28;
    static final BigDecimal DROP_THRESHOLD = new BigDecimal("0.95");
    static final BigDecimal DELOAD = new BigDecimal("0.90");
    static final int MIN_RIR_TO_PROGRESS = 2;
    static final int MIN_RIR_TO_RECALIBRATE = 3;

    private LoadProgression() {
    }

    public enum Action { SUBIR, MANTENER, BAJAR, RETOMAR }

    public enum Confidence { ALTA, MEDIA, BAJA }

    /**
     * Una serie. {@code effectiveLoadKg} es la carga real (con el peso
     * corporal en dominadas o fondos), sólo para comparar rendimiento; puede
     * ser null si no se conoce.
     */
    public record WorkSet(String setType, BigDecimal weightKg, int reps, BigDecimal rir, BigDecimal effectiveLoadKg) {
        boolean isWarmup() { return "calentamiento".equals(setType); }
    }

    /** Lo que se hizo de un ejercicio en una sesión. */
    public record Performance(UUID sessionId, Instant startedAt, LocalDate day, List<WorkSet> sets) {
    }

    /**
     * @param loadType       externa, corporal_lastre o corporal_asistida (en la
     *                       asistida, menos peso es más difícil)
     * @param carefulArea    zona delicada que carga el ejercicio (hombro...), o null
     */
    public record Params(RepRange range, BigDecimal incrementKg, String loadType, String carefulArea) {
        boolean assisted() { return "corporal_asistida".equals(loadType); }
    }

    public record Suggestion(Action action, BigDecimal weightKg, BigDecimal previousWeightKg, int repsTarget,
                             Confidence confidence, boolean rirMissing, String reason, Performance basedOn,
                             long daysSinceLast) {
    }

    /** Sugerencia para la próxima sesión, o null si no hay series con las que decidir. */
    public static Suggestion suggest(List<Performance> history, Params p, LocalDate today) {
        List<Performance> sessions = history.stream()
            .filter(h -> !workSets(h).isEmpty())
            .sorted(Comparator.comparing(Performance::startedAt))
            .toList();
        if (sessions.isEmpty()) return null;

        Performance last = sessions.getLast();
        long daysOff = ChronoUnit.DAYS.between(last.day(), today);

        // sesiones desde el último parón; la anterior a él sirve de referencia
        int start = 0;
        for (int i = 1; i < sessions.size(); i++) {
            if (ChronoUnit.DAYS.between(sessions.get(i - 1).day(), sessions.get(i).day()) > GAP_DAYS) start = i;
        }
        List<Performance> segment = sessions.subList(start, sessions.size());
        Performance beforeGap = start > 0 ? sessions.get(start - 1) : null;

        List<WorkSet> work = workSets(last);
        BigDecimal w = topWeight(work, p);
        List<WorkSet> top = work.stream().filter(s -> s.weightKg().compareTo(w) == 0).toList();
        int minReps = top.stream().mapToInt(WorkSet::reps).min().orElseThrow();
        List<WorkSet> withRir = top.stream().filter(s -> s.rir() != null).toList();
        boolean rirMissing = withRir.isEmpty();
        RepRange range = p.range();

        if (daysOff > GAP_DAYS) {
            return comeback(last, w, daysOff, p);
        }

        // caída de rendimiento sostenida
        if (segment.size() >= 3) {
            Double lastScore = score(segment.getLast());
            Double prevScore = score(segment.get(segment.size() - 2));
            Double best = segment.subList(Math.max(0, segment.size() - 6), segment.size() - 2).stream()
                .map(LoadProgression::score).filter(Objects::nonNull).max(Double::compare).orElse(null);
            if (lastScore != null && prevScore != null && best != null
                    && lastScore < best * DROP_THRESHOLD.doubleValue() && prevScore < best * DROP_THRESHOLD.doubleValue()) {
                long pct = Math.round((1 - Math.max(lastScore, prevScore) / best) * 100);
                BigDecimal target = easier(w, DELOAD, p);
                return new Suggestion(Action.BAJAR, target, w, range.max(), Confidence.MEDIA, rirMissing,
                        "Tu 1RM estimado lleva dos sesiones un " + pct + " % por debajo de tu mejor marca reciente. "
                                + "Descarga " + (p.assisted() ? with(target, p) : "a " + kg(target))
                                + " y vuelve a progresar desde ahí. Si coincide con exámenes "
                                + "o poco sueño, es normal.",
                        last, daysOff);
            }
        }

        // por debajo del rango
        if (minReps < range.min()) {
            Performance previous = segment.size() >= 2 ? segment.get(segment.size() - 2) : null;
            boolean twice = previous != null && workSets(previous).stream()
                .filter(s -> s.weightKg().compareTo(w) == 0)
                .mapToInt(WorkSet::reps).min().orElse(Integer.MAX_VALUE) < range.min();
            if (twice) {
                BigDecimal target = p.assisted() ? w.add(p.incrementKg()) : w.subtract(p.incrementKg()).max(BigDecimal.ZERO);
                return new Suggestion(Action.BAJAR, target, w, range.min(), Confidence.ALTA, rirMissing,
                        "Dos sesiones seguidas sin llegar a " + range.min() + " repeticiones " + with(w, p)
                                + (p.assisted() ? ". Sube la asistencia a " : ". Baja a ") + kg(target)
                                + " y trabaja en el rango " + rangeText(range) + ".",
                        last, daysOff);
            }
            return new Suggestion(Action.MANTENER, w, w, range.min(), Confidence.MEDIA, rirMissing,
                    "No llegaste a " + range.min() + " repeticiones en todas las series. Repite " + load(w, p)
                            + " e intenta llegar al mínimo del rango (" + rangeText(range) + ").",
                    last, daysOff);
        }

        // doble progresión
        if (minReps >= range.max()) {
            if (p.assisted() && w.signum() == 0) {
                return new Suggestion(Action.MANTENER, w, w, minReps + 1, rirMissing ? Confidence.MEDIA : Confidence.ALTA,
                        rirMissing, "Ya lo haces sin asistencia y llegas a " + range.max()
                                + " repeticiones: sigue sumando repeticiones.",
                        last, daysOff);
            }
            boolean hardSet = withRir.stream().anyMatch(s -> s.rir().intValue() < MIN_RIR_TO_PROGRESS);
            if (hardSet) {
                return new Suggestion(Action.MANTENER, w, w, range.max(), Confidence.ALTA, false,
                        "Llegaste a " + range.max() + " repeticiones, pero con menos de 2 en reserva. Consolida "
                                + load(w, p) + " una sesión más antes de " + (p.assisted() ? "quitar asistencia." : "subir."),
                        last, daysOff);
            }
            BigDecimal target = harder(w, p.incrementKg(), p);
            String why = "Hiciste " + range.max() + " o más repeticiones en todas las series " + with(w, p);
            boolean easy = !withRir.isEmpty() && withRir.size() == top.size()
                    && withRir.stream().allMatch(s -> s.rir().intValue() >= MIN_RIR_TO_RECALIBRATE);
            if (beforeGap != null && easy && !p.assisted()) {
                BigDecimal ceiling = topWeight(workSets(beforeGap), p);
                if (w.compareTo(ceiling.multiply(new BigDecimal("0.9"))) < 0) {
                    BigDecimal step = roundDown(w.multiply(p.carefulArea() == null ? new BigDecimal("0.10") : new BigDecimal("0.05")),
                            p.incrementKg()).max(p.incrementKg());
                    target = w.add(step).min(ceiling);
                    why += " y te sobraban 3 o más. Estás recalibrando tras el parón (antes movías " + kg(ceiling)
                            + "), así que subes algo más deprisa";
                }
            }
            String tail = rirMissing
                    ? ". Sin RIR apuntado, se aplica la doble progresión clásica; si alguna serie fue al fallo, repite el peso."
                    : ".";
            String next = !p.assisted() ? "sube a " + kg(target)
                    : target.signum() == 0 ? "prueba sin asistencia" : "baja la asistencia a " + kg(target);
            return new Suggestion(Action.SUBIR, target, w, range.min(), rirMissing ? Confidence.MEDIA : Confidence.ALTA,
                    rirMissing, why + ": " + next + " y vuelve a " + range.min() + " repeticiones" + tail,
                    last, daysOff);
        }

        int next = Math.min(range.max(), minReps + 1);
        if (p.assisted() && w.signum() == 0) {
            return new Suggestion(Action.MANTENER, w, w, next, rirMissing ? Confidence.MEDIA : Confidence.ALTA, rirMissing,
                    "Dentro del rango (" + rangeText(range) + ") y sin asistencia: busca " + next + " repeticiones.",
                    last, daysOff);
        }
        return new Suggestion(Action.MANTENER, w, w, next, rirMissing ? Confidence.MEDIA : Confidence.ALTA, rirMissing,
                "Dentro del rango (" + rangeText(range) + "): " + (p.assisted() ? "misma asistencia" : "mismo peso") + " y busca " + next
                        + " repeticiones. " + (p.assisted() ? "Quitarás asistencia" : "Subirás") + " cuando hagas " + range.max() + " en todas las series"
                        + " con 2 o más en reserva.",
                last, daysOff);
    }

    private static Suggestion comeback(Performance last, BigDecimal w, long daysOff, Params p) {
        BigDecimal factor = daysOff <= 84 ? new BigDecimal("0.9") : daysOff <= 182 ? new BigDecimal("0.8") : new BigDecimal("0.6");
        if (p.carefulArea() != null) factor = factor.subtract(new BigDecimal("0.1"));
        BigDecimal target = easier(w, factor, p);
        String when = daysOff < 63 ? (daysOff / 7) + " semanas" : Math.round(daysOff / 30.44) + " meses";
        String howMuch = p.assisted() ? "con más asistencia (" + kg(target) + ")"
                : w.signum() == 0 ? "sin lastre"
                : "con " + kg(target) + " (el " + factor.movePointRight(2).intValue() + " % de tus " + kg(w) + ")";
        StringBuilder reason = new StringBuilder("Hace ").append(when).append(" que no lo haces: vuelve ")
            .append(howMuch).append(", ").append(rangeText(p.range()))
            .append(" repeticiones dejando 3 en reserva. Las primeras sesiones sirven para recalibrar; ")
            .append("si te sale fácil, la app subirá más deprisa.");
        if (p.carefulArea() != null) {
            reason.append(" Carga tu ").append(p.carefulArea())
                .append(", así que empieza más suave y para si aparece dolor.");
        }
        return new Suggestion(Action.RETOMAR, target, w, p.range().min(), Confidence.BAJA,
                workSets(last).stream().allMatch(s -> s.rir() == null), reason.toString(), last, daysOff);
    }

    /** Series de trabajo: las efectivas; si no hay ninguna marcada así, todo menos el calentamiento. */
    static List<WorkSet> workSets(Performance perf) {
        List<WorkSet> effective = perf.sets().stream().filter(s -> "efectiva".equals(s.setType())).toList();
        return effective.isEmpty() ? perf.sets().stream().filter(s -> !s.isWarmup()).toList() : effective;
    }

    /** Peso de trabajo: el más pesado (en la asistida, el de menos asistencia). */
    private static BigDecimal topWeight(List<WorkSet> work, Params p) {
        Comparator<BigDecimal> order = p.assisted() ? Comparator.reverseOrder() : Comparator.naturalOrder();
        return work.stream().map(WorkSet::weightKg).max(order).orElseThrow();
    }

    /** Mejor 1RM estimado (Epley, hasta 12 repeticiones) de la sesión, o null si no se conoce la carga. */
    static Double score(Performance perf) {
        return workSets(perf).stream()
            .filter(s -> s.effectiveLoadKg() != null && s.effectiveLoadKg().signum() > 0)
            .map(s -> s.effectiveLoadKg().doubleValue() * (1 + Math.min(s.reps(), 12) / 30.0))
            .max(Double::compare).orElse(null);
    }

    private static BigDecimal harder(BigDecimal w, BigDecimal inc, Params p) {
        return p.assisted() ? w.subtract(inc).max(BigDecimal.ZERO) : w.add(inc);
    }

    /** Peso más fácil: un porcentaje del actual redondeado hacia abajo al incremento (al menos un escalón). */
    private static BigDecimal easier(BigDecimal w, BigDecimal factor, Params p) {
        BigDecimal inc = p.incrementKg();
        if (p.assisted()) {
            int steps = Math.max(1, BigDecimal.ONE.subtract(factor).multiply(BigDecimal.TEN).intValue());
            return w.add(inc.multiply(BigDecimal.valueOf(steps)));
        }
        if (w.signum() == 0) return w;
        BigDecimal target = roundDown(w.multiply(factor), inc);
        if (target.compareTo(w.subtract(inc)) > 0) target = w.subtract(inc);
        return target.max(w.compareTo(inc) > 0 ? inc : BigDecimal.ZERO).max(BigDecimal.ZERO);
    }

    static BigDecimal roundDown(BigDecimal value, BigDecimal inc) {
        return value.divide(inc, 0, RoundingMode.FLOOR).multiply(inc).stripTrailingZeros();
    }

    static String kg(BigDecimal kg) {
        return kg.stripTrailingZeros().toPlainString().replace('.', ',') + " kg";
    }

    /** "60 kg"; en la asistida, "20 kg de asistencia" o "sin asistencia". */
    private static String load(BigDecimal w, Params p) {
        if (!p.assisted()) return kg(w);
        return w.signum() == 0 ? "sin asistencia" : kg(w) + " de asistencia";
    }

    /** Como {@link #load}, con la preposición: "con 60 kg", "sin asistencia". */
    private static String with(BigDecimal w, Params p) {
        return p.assisted() && w.signum() == 0 ? load(w, p) : "con " + load(w, p);
    }

    private static String rangeText(RepRange r) {
        return r.min() + "–" + r.max();
    }

}
