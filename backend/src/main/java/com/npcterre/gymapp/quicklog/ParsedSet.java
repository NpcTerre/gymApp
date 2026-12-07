package com.npcterre.gymapp.quicklog;

import java.math.BigDecimal;

import com.npcterre.gymapp.workout.SetType;

/** Una serie reconocida en el texto. {@code rir} es null si no se indicó. */
public record ParsedSet(BigDecimal weightKg, int reps, BigDecimal rir, SetType type, String raw) {
}
