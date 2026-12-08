package com.npcterre.gymapp.training;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.npcterre.gymapp.training.LoadProgression.Performance;
import com.npcterre.gymapp.training.LoadProgression.WorkSet;
import com.npcterre.gymapp.training.TrainingGoal.RepRange;

/**
 * Lee el historial de cada ejercicio, decide rango e incremento (los del
 * usuario o los de su objetivo y material) y aplica {@link LoadProgression}.
 * <p>
 * Los ejercicios de calentamiento no tienen sugerencia, y en poleas,
 * máquinas y multipower sólo cuentan las sesiones del gimnasio actual
 * (columna {@code comparable_here} de {@code v_set_metrics}).
 */
@Service
public class LoadSuggestionService {

    /** Sesiones por ejercicio que se miran: de sobra para las reglas y la recalibración. */
    static final int SESSIONS_PER_EXERCISE = 10;

    private final JdbcClient jdbc;
    private final TrainingSettingsService settings;

    public LoadSuggestionService(JdbcClient jdbc, TrainingSettingsService settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    /** Sugerencias para todos los ejercicios hechos alguna vez (o sólo para uno). */
    public List<LoadSuggestion> suggestions(UUID userId, Long onlyExerciseId, LocalDate today) {
        Map<Long, List<Performance>> history = history(userId, onlyExerciseId);
        if (history.isEmpty()) return List.of();

        TrainingSettingsService.Profile profile = settings.profile(userId);
        Map<Long, TrainingSettingsService.RepRangeOverride> overrides = settings.repRangeOverrides(userId);
        Map<Long, ExerciseInfo> info = exerciseInfo(history.keySet());

        List<LoadSuggestion> result = new ArrayList<>();
        for (var entry : history.entrySet()) {
            ExerciseInfo ex = info.get(entry.getKey());
            var override = overrides.get(ex.id());
            RepRange range = override != null ? new RepRange(override.repMin(), override.repMax())
                    : profile.goal().repRangeFor(ex.movementPattern());
            BigDecimal increment = override != null && override.incrementKg() != null
                    ? override.incrementKg() : defaultIncrement(ex.equipment());
            String careful = carefulArea(ex, profile.carefulAreas());

            var s = LoadProgression.suggest(entry.getValue(),
                    new LoadProgression.Params(range, increment, ex.loadType(), careful), today);
            if (s == null) continue;
            result.add(new LoadSuggestion(ex.id(), ex.name(), ex.loadType(), s.action(), s.weightKg(),
                    s.previousWeightKg(), s.repsTarget(), range.min(), range.max(), increment, override != null,
                    s.confidence(), s.rirMissing(), s.reason(), careful, s.basedOn().sessionId(),
                    s.basedOn().startedAt(), s.basedOn().day(), s.daysSinceLast()));
        }
        return result;
    }

    /** Incremento habitual según el material (personalizable por ejercicio). */
    static BigDecimal defaultIncrement(String equipment) {
        return switch (equipment) {
            case "mancuernas" -> new BigDecimal("2");
            case "kettlebell" -> new BigDecimal("4");
            case "maquina", "maquina_discos" -> new BigDecimal("5");
            default -> new BigDecimal("2.5");
        };
    }

    /** Zona delicada (de las marcadas por el usuario) que carga el ejercicio, o null. */
    static String carefulArea(ExerciseInfo ex, List<String> areas) {
        for (String area : areas) {
            boolean loads = switch (area) {
                case "hombro" -> ex.movementPattern().startsWith("empuje_") || ex.primaryMuscle().startsWith("deltoide_");
                case "rodilla" -> ex.movementPattern().equals("sentadilla") || ex.movementPattern().equals("zancada")
                        || ex.primaryMuscle().equals("cuadriceps");
                case "lumbar" -> ex.movementPattern().equals("bisagra_cadera") || ex.primaryMuscle().equals("lumbar");
                case "codo" -> List.of("biceps", "triceps", "antebrazo").contains(ex.primaryMuscle());
                default -> false;
            };
            if (loads) return area;
        }
        return null;
    }

    private Map<Long, List<Performance>> history(UUID userId, Long onlyExerciseId) {
        record Row(long exerciseId, UUID sessionId, Instant startedAt, LocalDate localDay, String setType,
                   BigDecimal weightKg, int reps, BigDecimal rir, BigDecimal effectiveLoadKg) {
        }
        List<Row> rows = jdbc.sql("""
                WITH perf AS (
                    SELECT exercise_id, session_id,
                           row_number() OVER (PARTITION BY exercise_id ORDER BY min(started_at) DESC) AS rk
                    FROM v_set_metrics
                    WHERE user_id = :user AND (CAST(:exercise AS bigint) IS NULL OR exercise_id = :exercise)
                      AND comparable_here
                      AND exercise_id NOT IN (SELECT id FROM exercise WHERE is_warmup)
                    GROUP BY exercise_id, session_id
                )
                SELECT m.exercise_id, m.session_id, m.started_at, m.local_day, m.set_type,
                       m.weight_kg, m.reps, m.rir, m.effective_load_kg
                FROM v_set_metrics m
                JOIN perf p ON p.exercise_id = m.exercise_id AND p.session_id = m.session_id
                WHERE m.user_id = :user AND p.rk <= :limit AND m.comparable_here
                ORDER BY m.exercise_id, m.started_at, m.position
                """)
            .param("user", userId)
            .param("exercise", onlyExerciseId)
            .param("limit", SESSIONS_PER_EXERCISE)
            .query(Row.class)
            .list();

        Map<Long, Map<UUID, Performance>> grouped = new LinkedHashMap<>();
        for (Row r : rows) {
            grouped.computeIfAbsent(r.exerciseId(), k -> new LinkedHashMap<>())
                .computeIfAbsent(r.sessionId(), k -> new Performance(r.sessionId(), r.startedAt(), r.localDay(), new ArrayList<>()))
                .sets()
                .add(new WorkSet(r.setType(), r.weightKg(), r.reps(), r.rir(), r.effectiveLoadKg()));
        }
        Map<Long, List<Performance>> result = new LinkedHashMap<>();
        grouped.forEach((id, sessions) -> result.put(id, List.copyOf(sessions.values())));
        return result;
    }

    private Map<Long, ExerciseInfo> exerciseInfo(java.util.Collection<Long> ids) {
        Map<Long, ExerciseInfo> result = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT e.id, e.name, e.equipment, e.movement_pattern, e.load_type,
                       coalesce((SELECT em.muscle_code FROM exercise_muscle em
                                 WHERE em.exercise_id = e.id AND em.role = 'primario'), '') AS primary_muscle
                FROM exercise e WHERE e.id IN (:ids)
                """)
            .param("ids", ids)
            .query(ExerciseInfo.class)
            .list()
            .stream()
            .forEach(e -> result.put(e.id(), e));
        return result;
    }

    record ExerciseInfo(long id, String name, String equipment, String movementPattern, String loadType,
                        String primaryMuscle) {
        ExerciseInfo {
            Objects.requireNonNull(movementPattern);
        }
    }

    public record LoadSuggestion(long exerciseId, String exerciseName, String loadType,
                                 LoadProgression.Action action, BigDecimal weightKg, BigDecimal previousWeightKg,
                                 int repsTarget, int repMin, int repMax, BigDecimal incrementKg, boolean customRange,
                                 LoadProgression.Confidence confidence, boolean rirMissing, String reason,
                                 String carefulArea, UUID basedOnSessionId, Instant basedOnStartedAt,
                                 LocalDate basedOnDay, long daysSinceLast) {
    }
}
