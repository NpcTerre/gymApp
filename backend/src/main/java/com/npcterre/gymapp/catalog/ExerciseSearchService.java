package com.npcterre.gymapp.catalog;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resuelve texto libre a ejercicios del catálogo.
 *
 * <ol>
 *   <li>Coincidencia exacta del alias normalizado (sin tildes, minúsculas).</li>
 *   <li>Si no, similitud por trigramas (pg_trgm) sobre todos los alias, de
 *       forma que "pres plano libr" sigue encontrando el press banca.</li>
 * </ol>
 * Los alias del usuario tienen prioridad sobre los del catálogo, y cuando el
 * usuario confirma una sugerencia se guarda como alias "aprendido": la
 * siguiente vez la coincidencia es exacta.
 */
@Service
public class ExerciseSearchService {

    /** Por debajo de esta similitud no se sugiere nada. */
    static final double MIN_SIMILARITY = 0.3;

    private final JdbcClient jdbc;

    public ExerciseSearchService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<ExerciseMatch> search(UUID userId, String text, int limit) {
        Optional<ExerciseMatch> exact = findExact(userId, text);
        if (exact.isPresent()) {
            return List.of(exact.get());
        }
        return jdbc.sql("""
                SELECT DISTINCT ON (e.id)
                       e.id, e.name, e.equipment, em.muscle_code,
                       a.alias, similarity(a.alias_norm, gym_normalize(:text)) AS score, e.is_warmup
                FROM exercise_alias a
                JOIN exercise e ON e.id = a.exercise_id
                JOIN exercise_muscle em ON em.exercise_id = e.id AND em.role = 'primario'
                WHERE (a.owner_id IS NULL OR a.owner_id = :user)
                  AND (e.owner_id IS NULL OR e.owner_id = :user)
                  AND similarity(a.alias_norm, gym_normalize(:text)) >= :min
                ORDER BY e.id, score DESC
                """)
            .param("text", text)
            .param("user", userId)
            .param("min", MIN_SIMILARITY)
            .query(ExerciseSearchService::mapMatch)
            .list()
            .stream()
            .sorted((a, b) -> Double.compare(b.score(), a.score()))
            .limit(limit)
            .toList();
    }

    @Transactional(readOnly = true)
    public Optional<ExerciseMatch> findExact(UUID userId, String text) {
        return jdbc.sql("""
                SELECT e.id, e.name, e.equipment, em.muscle_code, a.alias, 1.0 AS score, e.is_warmup
                FROM exercise_alias a
                JOIN exercise e ON e.id = a.exercise_id
                JOIN exercise_muscle em ON em.exercise_id = e.id AND em.role = 'primario'
                WHERE a.alias_norm = gym_normalize(:text)
                  AND (a.owner_id IS NULL OR a.owner_id = :user)
                  AND (e.owner_id IS NULL OR e.owner_id = :user)
                ORDER BY a.owner_id NULLS LAST
                LIMIT 1
                """)
            .param("text", text)
            .param("user", userId)
            .query(ExerciseSearchService::mapMatch)
            .optional();
    }

    /** Ejercicios usados recientemente: lo primero que ve el usuario al buscar. */
    @Transactional(readOnly = true)
    public List<ExerciseMatch> recent(UUID userId, int limit) {
        return jdbc.sql("""
                SELECT e.id, e.name, e.equipment, em.muscle_code, e.name AS alias, 1.0 AS score, e.is_warmup
                FROM (
                    SELECT se.exercise_id, max(ws.started_at) AS last_used
                    FROM session_exercise se
                    JOIN workout_session ws ON ws.id = se.session_id
                    WHERE ws.user_id = :user
                    GROUP BY se.exercise_id
                ) r
                JOIN exercise e ON e.id = r.exercise_id
                JOIN exercise_muscle em ON em.exercise_id = e.id AND em.role = 'primario'
                ORDER BY r.last_used DESC
                LIMIT :limit
                """)
            .param("user", userId)
            .param("limit", limit)
            .query(ExerciseSearchService::mapMatch)
            .list();
    }

    /**
     * Catálogo completo visible para el usuario, con todos sus alias. La PWA lo
     * guarda en el móvil para poder buscar ejercicios sin conexión.
     */
    @Transactional(readOnly = true)
    public List<CatalogEntry> catalog(UUID userId) {
        return jdbc.sql("""
                SELECT e.id, e.name, e.equipment, em.muscle_code, e.is_warmup, e.load_type,
                       array_agg(a.alias ORDER BY a.alias) FILTER (WHERE a.alias IS NOT NULL) AS aliases
                FROM exercise e
                JOIN exercise_muscle em ON em.exercise_id = e.id AND em.role = 'primario'
                LEFT JOIN exercise_alias a ON a.exercise_id = e.id
                     AND (a.owner_id IS NULL OR a.owner_id = :user)
                WHERE e.owner_id IS NULL OR e.owner_id = :user
                GROUP BY e.id, e.name, e.equipment, em.muscle_code, e.is_warmup, e.load_type
                ORDER BY e.name
                """)
            .param("user", userId)
            .query((rs, row) -> {
                java.sql.Array array = rs.getArray(7);
                List<String> aliases = array == null ? List.of() : List.of((String[]) array.getArray());
                return new CatalogEntry(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getBoolean(5), rs.getString(6), aliases);
            })
            .list();
    }

    /** Un ejercicio del catálogo con todas las formas de escribirlo. */
    public record CatalogEntry(long exerciseId, String name, String equipment, String primaryMuscle,
                               boolean warmup, String loadType, List<String> aliases) {
    }

    /** Guarda un alias del usuario. Si ya existía para él, lo reasigna. */
    @Transactional
    public void learnAlias(UUID userId, long exerciseId, String alias, String source) {
        jdbc.sql("""
                INSERT INTO exercise_alias (exercise_id, alias, owner_id, source)
                VALUES (:exercise, :alias, :user, :source)
                ON CONFLICT (COALESCE(owner_id, '00000000-0000-0000-0000-000000000000'::uuid), alias_norm)
                DO UPDATE SET exercise_id = EXCLUDED.exercise_id, source = EXCLUDED.source
                """)
            .param("exercise", exerciseId)
            .param("alias", alias)
            .param("user", userId)
            .param("source", source)
            .update();
    }

    private static ExerciseMatch mapMatch(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new ExerciseMatch(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getDouble(6), rs.getBoolean(7));
    }
}
