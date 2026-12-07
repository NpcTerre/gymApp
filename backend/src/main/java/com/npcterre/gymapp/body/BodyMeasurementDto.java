package com.npcterre.gymapp.body;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

/**
 * Medidas de un día. Todas opcionales: se apunta sólo lo que se ha medido
 * (lo normal es pesarse a menudo y sacar la cinta métrica de vez en cuando).
 * Los rangos son de plausibilidad, para cazar erratas (75 → 7,5 o 750).
 */
public record BodyMeasurementDto(
        LocalDate measuredOn,   // en el PUT manda el de la URL
        @DecimalMin("30") @DecimalMax("300") BigDecimal weightKg,
        @DecimalMin("100") @DecimalMax("230") BigDecimal heightCm,
        @DecimalMin("2") @DecimalMax("70") BigDecimal bodyFatPct,
        @DecimalMin("50") @DecimalMax("200") BigDecimal chestCm,
        @DecimalMin("40") @DecimalMax("200") BigDecimal waistCm,
        @DecimalMin("50") @DecimalMax("200") BigDecimal hipCm,
        @DecimalMin("15") @DecimalMax("70") BigDecimal armCm,
        @DecimalMin("25") @DecimalMax("100") BigDecimal thighCm,
        @DecimalMin("20") @DecimalMax("70") BigDecimal neckCm,
        @DecimalMin("70") @DecimalMax("200") BigDecimal shouldersCm,
        @DecimalMin("15") @DecimalMax("60") BigDecimal forearmCm,
        @DecimalMin("20") @DecimalMax("70") BigDecimal calfCm,
        @Size(max = 500) String notes) {

    boolean isEmpty() {
        return weightKg == null && heightCm == null && bodyFatPct == null && chestCm == null && waistCm == null
                && hipCm == null && armCm == null && thighCm == null && neckCm == null && shouldersCm == null
                && forearmCm == null && calfCm == null;
    }

    BodyMeasurementDto withDay(LocalDate day) {
        return new BodyMeasurementDto(day, weightKg, heightCm, bodyFatPct, chestCm, waistCm, hipCm, armCm, thighCm,
                neckCm, shouldersCm, forearmCm, calfCm, notes);
    }
}
