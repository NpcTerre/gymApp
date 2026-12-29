package com.npcterre.gymapp.metrics;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.npcterre.gymapp.training.TrainingSettingsService;

/**
 * Lecturas de métricas sobre las vistas SQL de V3. Se usa JdbcClient en
 * lugar de JPA porque son consultas de agregación, no entidades.
 */
@Service
public class MetricsService {

    private final JdbcClient jdbc;
    private final TrainingSettingsService settings;

    public MetricsService(JdbcClient jdbc, TrainingSettingsService settings) {
        this.jdbc = jdbc;
        this.settings = settings;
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

    /**
     * Series efectivas por músculo en las últimas semanas (lunes a domingo),
     * con las semanas sin series a 0 y el objetivo de cada músculo.
     */
    public MuscleVolume muscleVolume(UUID userId, LocalDate today, int weeks) {
        LocalDate currentWeek = today.with(java.time.DayOfWeek.MONDAY);
        List<LocalDate> weekStarts = java.util.stream.IntStream.range(0, weeks)
            .mapToObj(i -> currentWeek.minusWeeks(weeks - 1 - i))
            .toList();
        Map<String, Map<LocalDate, WeeklyMuscleVolume>> byMuscle = new HashMap<>();
        for (WeeklyMuscleVolume v : weeklyVolume(userId, weekStarts.getFirst())) {
            byMuscle.computeIfAbsent(v.muscleCode(), k -> new HashMap<>()).put(v.weekStart(), v);
        }
        List<MuscleWeeks> muscles = settings.muscleTargets(userId).stream()
            .map(t -> {
                Map<LocalDate, WeeklyMuscleVolume> weeksOf = byMuscle.getOrDefault(t.muscleCode(), Map.of());
                return new MuscleWeeks(t.muscleCode(), t.muscleName(), t.bodyRegion(), t.minSets(), t.maxSets(),
                        t.custom(),
                        weekStarts.stream().map(w -> weeksOf.containsKey(w) ? weeksOf.get(w).effectiveSets() : BigDecimal.ZERO).toList(),
                        weekStarts.stream().map(w -> weeksOf.containsKey(w) && weeksOf.get(w).directSets() != null
                                ? weeksOf.get(w).directSets() : BigDecimal.ZERO).toList());
            })
            .toList();
        return new MuscleVolume(settings.goal(userId).code(), weekStarts, muscles);
    }

    /**
     * Récords de cada ejercicio: mejor 1RM estimado, serie más pesada y sesión con más volumen.
     * En los asistidos, la "más pesada" es la de menos asistencia.
     * En poleas, máquinas y multipower sólo cuentan las sesiones del gimnasio actual.
     */
    public List<ExerciseRecords> records(UUID userId) {
        return jdbc.sql("""
                WITH eff AS (
                    SELECT * FROM v_set_metrics WHERE user_id = :user AND is_effective AND comparable_here
                ),
                best_e1rm AS (
                    SELECT DISTINCT ON (exercise_id) exercise_id, e1rm_kg, weight_kg, reps, local_day
                    FROM eff WHERE e1rm_kg IS NOT NULL
                    ORDER BY exercise_id, e1rm_kg DESC, local_day
                ),
                heaviest AS (
                    SELECT DISTINCT ON (exercise_id) exercise_id, weight_kg, reps, local_day
                    FROM eff
                    ORDER BY exercise_id, CASE WHEN load_type = 'corporal_asistida' THEN -weight_kg ELSE weight_kg END DESC,
                             reps DESC, local_day
                ),
                sessions AS (
                    SELECT exercise_id, local_day, started_at, best_e1rm_kg, volume_kg
                    FROM v_exercise_progression WHERE user_id = :user AND effective_sets > 0 AND comparable_here
                ),
                best_volume AS (
                    SELECT DISTINCT ON (exercise_id) exercise_id, volume_kg, local_day
                    FROM sessions ORDER BY exercise_id, volume_kg DESC NULLS LAST, local_day
                ),
                latest AS (
                    SELECT DISTINCT ON (exercise_id) exercise_id, local_day, best_e1rm_kg
                    FROM sessions ORDER BY exercise_id, started_at DESC
                )
                SELECT e.id AS exercise_id, e.name AS exercise_name, e.load_type,
                       (SELECT count(*) FROM sessions s WHERE s.exercise_id = e.id) AS sessions,
                       l.local_day AS last_day, l.best_e1rm_kg AS last_e1rm_kg,
                       b.e1rm_kg AS best_e1rm_kg, b.weight_kg AS best_e1rm_weight_kg, b.reps AS best_e1rm_reps,
                       b.local_day AS best_e1rm_day,
                       h.weight_kg AS max_weight_kg, h.reps AS max_weight_reps, h.local_day AS max_weight_day,
                       v.volume_kg AS best_volume_kg, v.local_day AS best_volume_day
                FROM latest l
                JOIN exercise e ON e.id = l.exercise_id
                JOIN heaviest h ON h.exercise_id = e.id
                LEFT JOIN best_e1rm b ON b.exercise_id = e.id
                LEFT JOIN best_volume v ON v.exercise_id = e.id
                ORDER BY l.local_day DESC, e.name
                """)
            .param("user", userId)
            .query(ExerciseRecords.class)
            .list();
    }

    /** Récords por repeticiones: el mayor peso (o la menor asistencia) para al menos N repeticiones (mismo criterio de gimnasio). */
    public List<RepRecord> repRecords(UUID userId, long exerciseId) {
        return jdbc.sql("""
                SELECT DISTINCT ON (r.reps) r.reps, m.weight_kg, m.reps AS done_reps, m.local_day
                FROM unnest(ARRAY[1, 3, 5, 8, 10, 12, 15]) AS r(reps)
                JOIN v_set_metrics m ON m.reps >= r.reps
                WHERE m.user_id = :user AND m.exercise_id = :exercise AND m.is_effective AND m.comparable_here
                ORDER BY r.reps, CASE WHEN m.load_type = 'corporal_asistida' THEN -m.weight_kg ELSE m.weight_kg END DESC,
                         m.reps DESC, m.local_day
                """)
            .param("user", userId)
            .param("exercise", exerciseId)
            .query(RepRecord.class)
            .list();
    }

    public record MuscleVolume(String goal, List<LocalDate> weeks, List<MuscleWeeks> muscles) {
    }

    /** Un músculo con su objetivo y, por semana, series efectivas (con secundarios a 0,5) y directas. */
    public record MuscleWeeks(String muscleCode, String muscleName, String bodyRegion, BigDecimal minSets,
                              BigDecimal maxSets, boolean customTarget, List<BigDecimal> effectiveSets,
                              List<BigDecimal> directSets) {
    }

    public record ExerciseRecords(long exerciseId, String exerciseName, String loadType, long sessions,
                                  LocalDate lastDay, BigDecimal lastE1rmKg,
                                  BigDecimal bestE1rmKg, BigDecimal bestE1rmWeightKg, Integer bestE1rmReps,
                                  LocalDate bestE1rmDay,
                                  BigDecimal maxWeightKg, int maxWeightReps, LocalDate maxWeightDay,
                                  BigDecimal bestVolumeKg, LocalDate bestVolumeDay) {
    }

    public record RepRecord(int reps, BigDecimal weightKg, int doneReps, LocalDate localDay) {
    }

    public record ProgressionPoint(LocalDate localDay, UUID sessionId, BigDecimal bestE1rmKg,
                                   BigDecimal topWeightKg, BigDecimal volumeKg, long effectiveSets,
                                   long totalReps) {
    }

    public record WeeklyMuscleVolume(LocalDate weekStart, String muscleCode, String muscleName,
                                     BigDecimal effectiveSets, BigDecimal directSets, BigDecimal volumeKg) {
    }
}
