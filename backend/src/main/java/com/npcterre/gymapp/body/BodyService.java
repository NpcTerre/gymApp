package com.npcterre.gymapp.body;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Medidas corporales, sus ajustes y la fuerza relativa. Con JdbcClient, como
 * las métricas: son filas planas y un upsert por día, no hace falta JPA.
 */
@Service
public class BodyService {

    private static final String COLUMNS = """
            measured_on, weight_kg, height_cm, body_fat_pct, chest_cm, waist_cm, hip_cm, arm_cm, thigh_cm,
            neck_cm, shoulders_cm, forearm_cm, calf_cm, notes""";

    private final JdbcClient jdbc;

    public BodyService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<BodyMeasurementDto> list(UUID userId, LocalDate since) {
        return jdbc.sql("SELECT " + COLUMNS + """
                 FROM body_measurement
                WHERE user_id = :user AND measured_on >= :since
                ORDER BY measured_on""")
            .param("user", userId)
            .param("since", since)
            .query(BodyMeasurementDto.class)
            .list();
    }

    /**
     * Crea o sustituye las medidas de un día (PUT idempotente: la cola offline
     * puede reenviarlo sin duplicar nada). La clave es el día, no un id, porque
     * no tiene sentido tener dos mediciones distintas el mismo día.
     */
    @Transactional
    public BodyMeasurementDto save(UUID userId, LocalDate day, BodyMeasurementDto dto) {
        if (dto.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Apunta al menos una medida");
        }
        if (day.isAfter(LocalDate.now().plusDays(1))) {   // +1: margen por zona horaria
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La fecha no puede ser futura");
        }
        BodyMeasurementDto m = dto.withDay(day);
        jdbc.sql("""
                INSERT INTO body_measurement (user_id, measured_on, weight_kg, height_cm, body_fat_pct, chest_cm,
                       waist_cm, hip_cm, arm_cm, thigh_cm, neck_cm, shoulders_cm, forearm_cm, calf_cm, notes)
                VALUES (:user, :day, :weight, :height, :fat, :chest, :waist, :hip, :arm, :thigh, :neck,
                        :shoulders, :forearm, :calf, :notes)
                ON CONFLICT (user_id, measured_on) DO UPDATE SET
                    weight_kg = EXCLUDED.weight_kg, height_cm = EXCLUDED.height_cm,
                    body_fat_pct = EXCLUDED.body_fat_pct, chest_cm = EXCLUDED.chest_cm,
                    waist_cm = EXCLUDED.waist_cm, hip_cm = EXCLUDED.hip_cm, arm_cm = EXCLUDED.arm_cm,
                    thigh_cm = EXCLUDED.thigh_cm, neck_cm = EXCLUDED.neck_cm,
                    shoulders_cm = EXCLUDED.shoulders_cm, forearm_cm = EXCLUDED.forearm_cm,
                    calf_cm = EXCLUDED.calf_cm, notes = EXCLUDED.notes, updated_at = now()
                """)
            .param("user", userId)
            .param("day", day)
            .param("weight", m.weightKg())
            .param("height", m.heightCm())
            .param("fat", m.bodyFatPct())
            .param("chest", m.chestCm())
            .param("waist", m.waistCm())
            .param("hip", m.hipCm())
            .param("arm", m.armCm())
            .param("thigh", m.thighCm())
            .param("neck", m.neckCm())
            .param("shoulders", m.shouldersCm())
            .param("forearm", m.forearmCm())
            .param("calf", m.calfCm())
            .param("notes", m.notes() == null || m.notes().isBlank() ? null : m.notes().strip())
            .update();
        return m;
    }

    @Transactional
    public void delete(UUID userId, LocalDate day) {
        jdbc.sql("DELETE FROM body_measurement WHERE user_id = :user AND measured_on = :day")
            .param("user", userId)
            .param("day", day)
            .update();
    }

    @Transactional(readOnly = true)
    public BodySettingsDto settings(UUID userId) {
        return jdbc.sql("""
                SELECT fields, weigh_every_days, measure_every_days FROM body_settings WHERE user_id = :user""")
            .param("user", userId)
            .query((rs, i) -> new BodySettingsDto(
                    List.of((String[]) rs.getArray("fields").getArray()),
                    rs.getInt("weigh_every_days"),
                    rs.getInt("measure_every_days")))
            .optional()
            .orElse(BodySettingsDto.DEFAULTS);
    }

    @Transactional
    public BodySettingsDto saveSettings(UUID userId, BodySettingsDto dto) {
        // sin duplicados y conservando el orden elegido
        List<String> fields = List.copyOf(new LinkedHashSet<>(dto.fields()));
        List<String> unknown = fields.stream().filter(f -> !BodySettingsDto.KNOWN_FIELDS.contains(f)).toList();
        if (!unknown.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Medida desconocida: " + unknown);
        }
        jdbc.sql("""
                INSERT INTO body_settings (user_id, fields, weigh_every_days, measure_every_days)
                VALUES (:user, :fields, :weigh, :measure)
                ON CONFLICT (user_id) DO UPDATE SET fields = EXCLUDED.fields,
                    weigh_every_days = EXCLUDED.weigh_every_days,
                    measure_every_days = EXCLUDED.measure_every_days, updated_at = now()
                """)
            .param("user", userId)
            .param("fields", fields.toArray(String[]::new))
            .param("weigh", dto.weighEveryDays())
            .param("measure", dto.measureEveryDays())
            .update();
        return new BodySettingsDto(fields, dto.weighEveryDays(), dto.measureEveryDays());
    }

    /**
     * Fuerza relativa por semana (1RM estimado / peso corporal) de los
     * básicos con peso libre (barra o mancuernas, sin aislamientos) que más se
     * han entrenado en el periodo. En máquinas o gemelos el número no dice
     * nada (una prensa a 3× tu peso es normal), por eso se dejan fuera.
     * Si una semana no hay pesaje, se usa el último peso anterior; si no hay
     * ninguno, la semana no aparece.
     */
    @Transactional(readOnly = true)
    public List<RelativeStrengthPoint> relativeStrength(UUID userId, LocalDate since, int topExercises) {
        return jdbc.sql("""
                WITH top AS (
                    SELECT m.exercise_id
                    FROM v_set_metrics m
                    JOIN exercise e ON e.id = m.exercise_id
                    WHERE m.user_id = :user AND m.local_day >= :since AND m.is_effective
                      AND m.load_type = 'externa' AND m.e1rm_kg IS NOT NULL
                      AND e.equipment IN ('barra', 'mancuernas') AND e.movement_pattern <> 'aislamiento'
                    GROUP BY m.exercise_id
                    ORDER BY count(DISTINCT m.session_id) DESC, max(m.e1rm_kg) DESC
                    LIMIT :top
                ), weekly AS (
                    SELECT m.exercise_id, date_trunc('week', m.local_day)::date AS week_start, max(m.e1rm_kg) AS e1rm
                    FROM v_set_metrics m
                    JOIN top t ON t.exercise_id = m.exercise_id
                    WHERE m.user_id = :user AND m.local_day >= :since AND m.is_effective AND m.e1rm_kg IS NOT NULL
                    GROUP BY m.exercise_id, date_trunc('week', m.local_day)
                )
                SELECT w.exercise_id, e.name AS exercise_name, w.week_start, w.e1rm AS e1rm_kg,
                       bw.kg AS body_weight_kg, round(w.e1rm / bw.kg, 2) AS ratio
                FROM weekly w
                JOIN exercise e ON e.id = w.exercise_id
                CROSS JOIN LATERAL (
                    SELECT coalesce(
                        (SELECT avg_weight_kg FROM v_weekly_body_weight v
                          WHERE v.user_id = :user AND v.week_start = w.week_start),
                        (SELECT b.weight_kg FROM body_measurement b
                          WHERE b.user_id = :user AND b.weight_kg IS NOT NULL AND b.measured_on < w.week_start
                          ORDER BY b.measured_on DESC LIMIT 1)) AS kg
                ) bw
                WHERE bw.kg IS NOT NULL
                ORDER BY e.name, w.week_start
                """)
            .param("user", userId)
            .param("since", since)
            .param("top", topExercises)
            .query(RelativeStrengthPoint.class)
            .list();
    }
}
