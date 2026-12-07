package com.npcterre.gymapp.workout;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Representación de una sesión completa, igual a la entrada y a la salida.
 * Los ids los genera el cliente (UUID), lo que permite registrar sin
 * conexión y reenviar la misma sesión varias veces sin duplicarla.
 */
public record SessionDto(
        @NotNull UUID id,
        @Size(max = 60) String label,
        @NotNull Instant startedAt,
        Instant endedAt,
        @Min(1) @Max(10) Integer sessionRpe,
        @Size(max = 2000) String notes,
        @NotNull @Size(max = 40) List<@Valid ExerciseEntry> exercises) {

    public record ExerciseEntry(
            @NotNull UUID id,
            long exerciseId,
            String exerciseName,          // sólo en respuestas
            @Size(max = 500) String notes,
            @NotNull @Size(max = 30) List<@Valid SetEntry> sets) {
    }

    public record SetEntry(
            @NotNull UUID id,
            @NotNull SetType setType,
            @NotNull @DecimalMin("0") @DecimalMax("1000") BigDecimal weightKg,
            @Min(1) @Max(100) int reps,
            @DecimalMin("0") @DecimalMax("10") BigDecimal rir,
            @Size(max = 200) String rawInput,
            Instant performedAt) {
    }
}
