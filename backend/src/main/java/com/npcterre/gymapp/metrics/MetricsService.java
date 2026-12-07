package com.npcterre.gymapp.metrics;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Lecturas de métricas sobre las vistas SQL de V3. Se usa JdbcClient en
 * lugar de JPA porque son consultas de agregación, no entidades.
 */
@Service
public class MetricsService {

    private final JdbcClient jdbc;

    public MetricsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Un punto por sesión: mejor 1RM estimado, serie más pesada y volumen. */
    public List<ProgressionPoint> progression(UUID userId, long exerciseId, LocalDate since) {
        return jdbc.sql("""
                SELECT local_day, session_id, best_e1rm_kg, top_weight_kg, volume_kg, effective_sets, total_reps
                FROM v_exercise_progression
                WHERE user_id = :user AND exercise_id = :exercise AND local_day >= :since
                  AND effective_sets > 0
                ORDER BY local_day
                """)
            .param("user", userId)
            .param("exercise", exerciseId)
            .param("since", since)
            .query(ProgressionPoint.class)
            .list();
    }

    /** Series efectivas por músculo y semana. */
    public List<WeeklyMuscleVolume> weeklyVolume(UUID userId, LocalDate since) {
        return jdbc.sql("""
                SELECT v.week_start, v.muscle_code, m.name AS muscle_name,
                       v.effective_sets, v.direct_sets, v.volume_kg
                FROM v_weekly_muscle_volume v
                JOIN muscle m ON m.code = v.muscle_code
                WHERE v.user_id = :user AND v.week_start >= :since
                ORDER BY v.week_start, v.muscle_code
                """)
            .param("user", userId)
            .param("since", since)
            .query(WeeklyMuscleVolume.class)
            .list();
    }

    public record ProgressionPoint(LocalDate localDay, UUID sessionId, BigDecimal bestE1rmKg,
                                   BigDecimal topWeightKg, BigDecimal volumeKg, long effectiveSets,
                                   long totalReps) {
    }

    public record WeeklyMuscleVolume(LocalDate weekStart, String muscleCode, String muscleName,
                                     BigDecimal effectiveSets, BigDecimal directSets, BigDecimal volumeKg) {
    }
}
