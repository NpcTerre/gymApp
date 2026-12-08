package com.npcterre.gymapp.training;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Gimnasio de cada sesión. Barra y mancuernas pesan lo mismo en cualquier
 * sitio, pero poleas, máquinas y multipower no: en esos materiales las
 * sugerencias de carga y los récords sólo miran las sesiones del gimnasio
 * actual (ver {@code comparable_here} en V8__gimnasios.sql). Cambiar de
 * gimnasio no borra ni mueve nada del historial.
 */
@Service
public class GymService {

    private final JdbcClient jdbc;

    public GymService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Gimnasio actual del usuario: el que se pone a las sesiones nuevas. */
    public Optional<Long> currentGymId(UUID userId) {
        return jdbc.sql("SELECT current_gym_id FROM training_settings WHERE user_id = :user AND current_gym_id IS NOT NULL")
            .param("user", userId)
            .query(Long.class)
            .optional();
    }

    /** Gimnasios del usuario con cuántas sesiones tiene en cada uno. El de id null son las sesiones sin gimnasio. */
    public List<GymSummary> gyms(UUID userId) {
        return jdbc.sql("""
                WITH per_gym AS (
                    SELECT ws.gym_id, count(*) AS sessions,
                           min((ws.started_at AT TIME ZONE u.timezone)::date) AS first_day,
                           max((ws.started_at AT TIME ZONE u.timezone)::date) AS last_day
                    FROM workout_session ws JOIN app_user u ON u.id = ws.user_id
                    WHERE ws.user_id = :user
                    GROUP BY ws.gym_id
                )
                SELECT g.id, g.name, coalesce(p.sessions, 0) AS sessions, p.first_day, p.last_day,
                       coalesce(g.id = ts.current_gym_id, false) AS current
                FROM gym g
                LEFT JOIN per_gym p ON p.gym_id = g.id
                LEFT JOIN training_settings ts ON ts.user_id = g.user_id
                WHERE g.user_id = :user
                UNION ALL
                SELECT NULL, NULL, p.sessions, p.first_day, p.last_day, false
                FROM per_gym p WHERE p.gym_id IS NULL
                ORDER BY 5 DESC NULLS LAST
                """)
            .param("user", userId)
            .query(GymSummary.class)
            .list();
    }

    /**
     * Marca el gimnasio actual (se crea si no existía). Con {@code since},
     * las sesiones de ese día en adelante pasan a ese gimnasio: sirve para
     * las que ya se apuntaron allí antes de indicarlo.
     */
    @Transactional
    public void setCurrent(UUID userId, String name, LocalDate since) {
        String clean = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        if (clean.isEmpty() || clean.length() > 80) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nombre de gimnasio no válido");
        }
        long gymId = jdbc.sql("""
                SELECT id FROM gym WHERE user_id = :user AND gym_normalize(name) = gym_normalize(:name)
                """)
            .param("user", userId)
            .param("name", clean)
            .query(Long.class)
            .optional()
            .orElseGet(() -> jdbc.sql("INSERT INTO gym (user_id, name) VALUES (:user, :name) RETURNING id")
                .param("user", userId)
                .param("name", clean)
                .query(Long.class)
                .single());

        jdbc.sql("""
                INSERT INTO training_settings (user_id, current_gym_id) VALUES (:user, :gym)
                ON CONFLICT (user_id) DO UPDATE SET current_gym_id = EXCLUDED.current_gym_id, updated_at = now()
                """)
            .param("user", userId)
            .param("gym", gymId)
            .update();

        if (since != null) {
            jdbc.sql("""
                    UPDATE workout_session ws SET gym_id = :gym
                    FROM app_user u
                    WHERE u.id = ws.user_id AND ws.user_id = :user
                      AND (ws.started_at AT TIME ZONE u.timezone)::date >= :since
                    """)
                .param("gym", gymId)
                .param("user", userId)
                .param("since", since)
                .update();
        }
    }

    /** Sin gimnasio actual: todo vuelve a compararse con todo, como antes. */
    @Transactional
    public void clearCurrent(UUID userId) {
        jdbc.sql("UPDATE training_settings SET current_gym_id = NULL, updated_at = now() WHERE user_id = :user")
            .param("user", userId)
            .update();
    }

    /** @param id null = sesiones sin gimnasio (las de antes de indicar ninguno) */
    public record GymSummary(Long id, String name, long sessions, LocalDate firstDay, LocalDate lastDay,
                             boolean current) {
    }
}
