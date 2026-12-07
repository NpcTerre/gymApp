package com.npcterre.gymapp.body;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Fuerza relativa de una semana: mejor 1RM estimado del ejercicio dividido
 * entre el peso corporal medio de esa semana (o el último conocido).
 */
public record RelativeStrengthPoint(long exerciseId, String exerciseName, LocalDate weekStart,
                                    BigDecimal e1rmKg, BigDecimal bodyWeightKg, BigDecimal ratio) {
}
