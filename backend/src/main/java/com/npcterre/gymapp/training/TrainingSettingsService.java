package com.npcterre.gymapp.training;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Objetivo del usuario y sus personalizaciones (series por músculo, rango de
 * repeticiones e incremento por ejercicio). Si no hay nada guardado, valen
 * los valores por defecto del objetivo (hipertrofia si no se ha elegido).
 */
@Service
public class TrainingSettingsService {

    public static final TrainingGoal DEFAULT_GOAL = TrainingGoal.HIPERTROFIA;

    private final JdbcClient jdbc;

    public TrainingSettingsService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Zonas delicadas que se pueden marcar. */
    public static final List<String> CAREFUL_AREAS = List.of("hombro", "rodilla", "lumbar", "codo");

    public TrainingGoal goal(UUID userId) {
        return profile(userId).goal();
    }

    public Profile profile(UUID userId) {
        return jdbc.sql("SELECT goal, careful_areas FROM training_settings WHERE user_id = :user")
            .param("user", userId)
            .query((rs, i) -> new Profile(TrainingGoal.fromCode(rs.getString("goal")),
                    List.of((String[]) rs.getArray("careful_areas").getArray())))
            .optional()
            .orElse(new Profile(DEFAULT_GOAL, List.of()));
    }

    @Transactional
    public void setProfile(UUID userId, TrainingGoal goal, List<String> carefulAreas) {
        List<String> areas = carefulAreas == null ? List.of() : carefulAreas.stream().distinct().toList();
        if (!CAREFUL_AREAS.containsAll(areas)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Zona desconocida. Valen: " + CAREFUL_AREAS);
        }
        jdbc.sql("""
                INSERT INTO training_settings (user_id, goal, careful_areas) VALUES (:user, :goal, :areas)
                ON CONFLICT (user_id) DO UPDATE
                    SET goal = EXCLUDED.goal, careful_areas = EXCLUDED.careful_areas, updated_at = now()
                """)
            .param("user", userId)
            .param("goal", goal.code())
            .param("areas", areas.toArray(String[]::new))
            .update();
    }

    public record Profile(TrainingGoal goal, List<String> carefulAreas) {
    }

    /** Objetivo de series semanales de cada músculo: personalizado o el del objetivo general. */
    public List<MuscleTarget> muscleTargets(UUID userId) {
        TrainingGoal goal = goal(userId);
        Map<String, MuscleTarget> custom = jdbc.sql("""
                SELECT t.muscle_code, m.name AS muscle_name, m.body_region, t.min_sets, t.max_sets, true AS custom
                FROM muscle_volume_target t JOIN muscle m ON m.code = t.muscle_code
                WHERE t.user_id = :user
                """)
            .param("user", userId)
            .query(MuscleTarget.class)
            .list()
            .stream()
            .collect(Collectors.toMap(MuscleTarget::muscleCode, Function.identity()));

        return jdbc.sql("SELECT code, name, body_region FROM muscle WHERE tracks_volume ORDER BY body_region DESC, name")
            .query((rs, i) -> custom.getOrDefault(rs.getString("code"),
                    new MuscleTarget(rs.getString("code"), rs.getString("name"), rs.getString("body_region"),
                            goal.minWeeklySets(), goal.maxWeeklySets(), false)))
            .list();
    }

    @Transactional
    public void setMuscleTarget(UUID userId, String muscleCode, BigDecimal minSets, BigDecimal maxSets) {
        if (minSets.compareTo(maxSets) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El mínimo no puede ser mayor que el máximo");
        }
        requireMuscle(muscleCode);
        jdbc.sql("""
                INSERT INTO muscle_volume_target (user_id, muscle_code, min_sets, max_sets)
                VALUES (:user, :muscle, :min, :max)
                ON CONFLICT (user_id, muscle_code) DO UPDATE SET min_sets = EXCLUDED.min_sets, max_sets = EXCLUDED.max_sets
                """)
            .param("user", userId)
            .param("muscle", muscleCode)
            .param("min", minSets.setScale(1, RoundingMode.HALF_UP))
            .param("max", maxSets.setScale(1, RoundingMode.HALF_UP))
            .update();
    }

    @Transactional
    public void resetMuscleTarget(UUID userId, String muscleCode) {
        jdbc.sql("DELETE FROM muscle_volume_target WHERE user_id = :user AND muscle_code = :muscle")
            .param("user", userId).param("muscle", muscleCode).update();
    }

    /** Rangos personalizados por ejercicio. */
    public Map<Long, RepRangeOverride> repRangeOverrides(UUID userId) {
        return jdbc.sql("SELECT exercise_id, rep_min, rep_max, increment_kg FROM exercise_rep_range WHERE user_id = :user")
            .param("user", userId)
            .query(RepRangeOverride.class)
            .list()
            .stream()
            .collect(Collectors.toMap(RepRangeOverride::exerciseId, Function.identity()));
    }

    @Transactional
    public void setRepRange(UUID userId, long exerciseId, int repMin, int repMax, BigDecimal incrementKg) {
        if (repMin < 1 || repMax > 30 || repMin > repMax) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rango de repeticiones no válido");
        }
        if (incrementKg != null && (incrementKg.signum() <= 0 || incrementKg.compareTo(BigDecimal.valueOf(20)) > 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Incremento no válido");
        }
        boolean visible = jdbc.sql("SELECT count(*) FROM exercise WHERE id = :id AND (owner_id IS NULL OR owner_id = :user)")
            .param("id", exerciseId).param("user", userId).query(Integer.class).single() > 0;
        if (!visible) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ejercicio desconocido");
        }
        jdbc.sql("""
                INSERT INTO exercise_rep_range (user_id, exercise_id, rep_min, rep_max, increment_kg)
                VALUES (:user, :exercise, :min, :max, :inc)
                ON CONFLICT (user_id, exercise_id) DO UPDATE
                    SET rep_min = EXCLUDED.rep_min, rep_max = EXCLUDED.rep_max, increment_kg = EXCLUDED.increment_kg
                """)
            .param("user", userId)
            .param("exercise", exerciseId)
            .param("min", repMin)
            .param("max", repMax)
            .param("inc", incrementKg)
            .update();
    }

    @Transactional
    public void resetRepRange(UUID userId, long exerciseId) {
        jdbc.sql("DELETE FROM exercise_rep_range WHERE user_id = :user AND exercise_id = :exercise")
            .param("user", userId).param("exercise", exerciseId).update();
    }

    private void requireMuscle(String code) {
        Optional<String> found = jdbc.sql("SELECT code FROM muscle WHERE code = :code AND tracks_volume").param("code", code)
            .query(String.class).optional();
        if (found.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Músculo desconocido");
        }
    }

    public record MuscleTarget(String muscleCode, String muscleName, String bodyRegion,
                               BigDecimal minSets, BigDecimal maxSets, boolean custom) {
    }

    public record RepRangeOverride(long exerciseId, int repMin, int repMax, BigDecimal incrementKg) {
    }
}
