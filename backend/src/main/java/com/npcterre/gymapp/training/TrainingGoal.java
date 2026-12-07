package com.npcterre.gymapp.training;

import java.math.BigDecimal;

/**
 * Objetivo de entrenamiento y sus valores por defecto.
 *
 * <ul>
 *   <li>Series efectivas por músculo y semana: rangos habituales en la
 *       literatura (unas 10-20 para hipertrofia; con un tercio de ese
 *       volumen se mantiene lo ganado).</li>
 *   <li>Rango de repeticiones para la doble progresión: distinto en básicos
 *       (multiarticulares, más carga) y en ejercicios de aislamiento.</li>
 * </ul>
 * Todo se puede personalizar por músculo y por ejercicio.
 */
public enum TrainingGoal {

    FUERZA("fuerza", 6, 10, new RepRange(3, 6), new RepRange(6, 10)),
    HIPERTROFIA("hipertrofia", 10, 20, new RepRange(6, 10), new RepRange(8, 12)),
    MANTENIMIENTO("mantenimiento", 4, 8, new RepRange(6, 10), new RepRange(8, 12));

    private final String code;
    private final BigDecimal minWeeklySets;
    private final BigDecimal maxWeeklySets;
    private final RepRange compoundReps;
    private final RepRange isolationReps;

    TrainingGoal(String code, int minWeeklySets, int maxWeeklySets, RepRange compoundReps, RepRange isolationReps) {
        this.code = code;
        this.minWeeklySets = BigDecimal.valueOf(minWeeklySets);
        this.maxWeeklySets = BigDecimal.valueOf(maxWeeklySets);
        this.compoundReps = compoundReps;
        this.isolationReps = isolationReps;
    }

    public String code() { return code; }
    public BigDecimal minWeeklySets() { return minWeeklySets; }
    public BigDecimal maxWeeklySets() { return maxWeeklySets; }

    /** Rango por defecto según el patrón de movimiento del ejercicio. */
    public RepRange repRangeFor(String movementPattern) {
        return isIsolation(movementPattern) ? isolationReps : compoundReps;
    }

    static boolean isIsolation(String movementPattern) {
        return "aislamiento".equals(movementPattern) || "core".equals(movementPattern);
    }

    public static TrainingGoal fromCode(String code) {
        for (TrainingGoal g : values()) {
            if (g.code.equalsIgnoreCase(code)) return g;
        }
        throw new IllegalArgumentException("Objetivo desconocido: " + code);
    }

    /** Rango de repeticiones [min, max] de la doble progresión. */
    public record RepRange(int min, int max) {
        public RepRange {
            if (min < 1 || max < min) throw new IllegalArgumentException("Rango de repeticiones no válido");
        }
    }
}
