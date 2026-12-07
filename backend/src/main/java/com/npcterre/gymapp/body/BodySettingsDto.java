package com.npcterre.gymapp.body;

import java.util.List;
import java.util.Set;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Qué medidas se apuntan y cada cuántos días toca pesarse y medirse. */
public record BodySettingsDto(
        @NotNull @Size(min = 1, max = 12) List<String> fields,
        @Min(1) @Max(90) int weighEveryDays,
        @Min(1) @Max(180) int measureEveryDays) {

    /** Claves válidas, las mismas que las propiedades de {@link BodyMeasurementDto}. */
    static final Set<String> KNOWN_FIELDS = Set.of("weightKg", "heightCm", "bodyFatPct", "chestCm", "waistCm",
            "hipCm", "armCm", "thighCm", "neckCm", "shouldersCm", "forearmCm", "calfCm");

    static final BodySettingsDto DEFAULTS = new BodySettingsDto(
            List.of("weightKg", "waistCm", "chestCm", "armCm", "thighCm", "hipCm"), 7, 14);
}
