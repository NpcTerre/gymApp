package com.npcterre.gymapp.catalog;

/**
 * Resultado de buscar un ejercicio por texto.
 *
 * @param matchedAlias el alias que ha coincidido ("press plano libre")
 * @param score        similitud 0..1 (1 = coincidencia exacta de alias)
 * @param warmup       ejercicio de calentamiento: no cuenta en volumen, récords ni sugerencias
 */
public record ExerciseMatch(long exerciseId, String name, String equipment, String primaryMuscle,
                            String matchedAlias, double score, boolean warmup) {

    public boolean exact() {
        return score >= 1.0;
    }
}
