package com.npcterre.gymapp;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Tests de extremo a extremo contra PostgreSQL: migraciones, catálogo,
 * entrada rápida, guardado idempotente, "repetir sesión" y métricas.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AsOwner.class})
class ApiIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JdbcClient jdbc;

    @Test
    void catalogResolvesAliasesExactlyAndFuzzily() {
        assertThat(mvc.get().uri("/api/exercises").param("q", "Press Plano Libre"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[0].name", v -> v.assertThat().isEqualTo("Press banca con barra"))
            .hasPathSatisfying("$[0].score", v -> v.assertThat().isEqualTo(1.0));

        // con erratas y sin tildes sigue encontrándolo, como sugerencia (score < 1)
        assertThat(mvc.get().uri("/api/exercises").param("q", "pres plano libr"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[0].name", v -> v.assertThat().isEqualTo("Press banca con barra"));

        assertThat(mvc.get().uri("/api/exercises").param("q", "jalón al pecho"))
            .bodyJson()
            .hasPathSatisfying("$[0].primaryMuscle", v -> v.assertThat().isEqualTo("dorsal"));

        assertThat(mvc.get().uri("/api/exercises/{id}", exerciseId("Press banca con barra")))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.muscles.length()", v -> v.assertThat().isEqualTo(3));
    }

    @Test
    void fullCatalogIncludesAliasesForOfflineSearch() {
        assertThat(mvc.get().uri("/api/exercises/catalog"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.length()", v -> v.assertThat().asNumber().satisfies(n -> assertThat(n.intValue()).isGreaterThanOrEqualTo(60)))
            .hasPathSatisfying("$[?(@.name == 'Press banca con barra')].aliases[*]",
                    v -> v.assertThat().asArray().contains("press plano libre"));
    }

    @Test
    void learnedAliasBecomesAnExactMatch() {
        long rowId = exerciseId("Remo en polea baja");

        assertThat(mvc.post().uri("/api/exercises/{id}/aliases", rowId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"alias\": \"Remo Gironda agarre V\"}"))
            .hasStatus(HttpStatus.NO_CONTENT);

        assertThat(mvc.get().uri("/api/exercises").param("q", "remo gironda agarre v"))
            .bodyJson()
            .hasPathSatisfying("$[0].exerciseId", v -> v.assertThat().isEqualTo((int) rowId))
            .hasPathSatisfying("$[0].score", v -> v.assertThat().isEqualTo(1.0));
    }

    @Test
    void quickLogParsesTextAndProposesTheExercise() {
        assertThat(mvc.post().uri("/api/quick-log/parse")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"text": "Press Plano Libre 40-10/50-8/45-8\\nsentadilla c60-5 100-5x3 r2"}
                        """))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.length()", v -> v.assertThat().isEqualTo(2))
            .hasPathSatisfying("$[0].parsed.sets.length()", v -> v.assertThat().isEqualTo(3))
            .hasPathSatisfying("$[0].candidates[0].name", v -> v.assertThat().isEqualTo("Press banca con barra"))
            .hasPathSatisfying("$[1].parsed.sets.length()", v -> v.assertThat().isEqualTo(4))
            .hasPathSatisfying("$[1].candidates[0].name", v -> v.assertThat().isEqualTo("Sentadilla con barra"));
    }

    @Test
    void savingTheSameSessionTwiceIsIdempotentAndUpdatesReplaceSets() {
        UUID sessionId = UUID.randomUUID();
        UUID entryId = UUID.randomUUID();
        UUID set1 = UUID.randomUUID();
        UUID set2 = UUID.randomUUID();
        long bench = exerciseId("Press banca con barra");

        String body = session(sessionId, entryId, bench, set1, set2, 8);
        assertThat(put(sessionId, body)).hasStatusOk();
        assertThat(put(sessionId, body)).hasStatusOk(); // reenvío desde la cola offline

        assertThat(countSets(sessionId)).isEqualTo(2);

        // corregir las reps de la segunda serie con los mismos ids
        assertThat(put(sessionId, session(sessionId, entryId, bench, set1, set2, 6)))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.exercises[0].sets[1].reps", v -> v.assertThat().isEqualTo(6))
            .hasPathSatisfying("$.exercises[0].exerciseName", v -> v.assertThat().isEqualTo("Press banca con barra"));
        assertThat(countSets(sessionId)).isEqualTo(2);
    }

    @Test
    void aForgottenSessionNeverLastsMoreThanThreeHours() {
        // dentro del límite se respeta la hora de fin
        assertThat(savedEnd("2026-12-07T20:30:00Z", "2026-12-07T18:40:00Z")).isEqualTo("2026-12-07T20:30:00Z");
        // cerrada al día siguiente: termina en la última serie
        assertThat(savedEnd("2026-12-08T09:00:00Z", "2026-12-07T18:40:00Z")).isEqualTo("2026-12-07T18:40:00Z");
        // con series pasadas las 3 horas: se queda en 3 horas, sin perder ninguna
        assertThat(savedEnd("2026-12-08T09:00:00Z", "2026-12-08T08:50:00Z")).isEqualTo("2026-12-07T20:30:00Z");
    }

    /** Guarda una sesión empezada a las 17:30 y devuelve la hora de fin que queda en la base de datos. */
    private String savedEnd(String endedAt, String lastSetAt) {
        UUID id = UUID.randomUUID();
        String body = session(id, UUID.randomUUID(), exerciseId("Press banca con barra"),
                UUID.randomUUID(), UUID.randomUUID(), 8)
            .replace("\"startedAt\"", "\"endedAt\": \"" + endedAt + "\", \"startedAt\"")
            .replace("\"rir\": 2", "\"rir\": 2, \"performedAt\": \"" + lastSetAt + "\"");
        assertThat(put(id, body)).hasStatusOk();
        assertThat(countSets(id)).isEqualTo(2);
        return jdbc.sql("SELECT ended_at FROM workout_session WHERE id = :id").param("id", id)
            .query(java.time.OffsetDateTime.class).single().toInstant().toString();
    }

    @Test
    void repeatReturnsADraftWithNewIdsAndPreviousWeights() {
        UUID sessionId = UUID.randomUUID();
        long squat = exerciseId("Sentadilla con barra");
        put(sessionId, session(sessionId, UUID.randomUUID(), squat, UUID.randomUUID(), UUID.randomUUID(), 5)
                .replace("\"label\": \"Empuje\"", "\"label\": \"Pierna test\""));

        MvcTestResult draft = mvc.get().uri("/api/sessions/repeat").param("label", "pierna TEST").exchange();
        assertThat(draft).hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.label", v -> v.assertThat().isEqualTo("Pierna test"))
            .hasPathSatisfying("$.exercises[0].exerciseId", v -> v.assertThat().isEqualTo((int) squat))
            .hasPathSatisfying("$.exercises[0].sets[1].weightKg", v -> v.assertThat().isEqualTo(60.0))
            .hasPathSatisfying("$.id", v -> v.assertThat().isNotEqualTo(sessionId.toString()));
    }

    @Test
    void rejectsInvalidSetsAndUnknownExercises() {
        UUID id = UUID.randomUUID();
        assertThat(put(id, session(id, UUID.randomUUID(), exerciseId("Press banca con barra"),
                UUID.randomUUID(), UUID.randomUUID(), 0)))
            .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(put(id, session(id, UUID.randomUUID(), 999_999L, UUID.randomUUID(), UUID.randomUUID(), 8)))
            .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void weeklyVolumeCountsSecondaryMusclesAtHalf() {
        UUID sessionId = UUID.randomUUID();
        put(sessionId, session(sessionId, UUID.randomUUID(), exerciseId("Press banca con barra"),
                UUID.randomUUID(), UUID.randomUUID(), 8));

        // 1 serie de calentamiento (no cuenta) + 1 efectiva: pecho +1, tríceps +0,5
        BigDecimalPair sets = jdbc.sql("""
                SELECT sum(effective_sets) FILTER (WHERE muscle_code = 'pecho')   AS pecho,
                       sum(effective_sets) FILTER (WHERE muscle_code = 'triceps') AS triceps
                FROM v_weekly_muscle_volume v
                JOIN workout_session ws ON ws.user_id = v.user_id
                WHERE ws.id = :id AND v.week_start = date_trunc('week', (ws.started_at AT TIME ZONE 'Europe/Madrid'))::date
                """)
            .param("id", sessionId)
            .query(BigDecimalPair.class)
            .single();
        assertThat(sets.pecho()).isGreaterThanOrEqualTo(new java.math.BigDecimal("1"));
        assertThat(sets.triceps().multiply(java.math.BigDecimal.TWO)).isEqualByComparingTo(sets.pecho());

        assertThat(mvc.get().uri("/api/metrics/progression/{id}", exerciseId("Press banca con barra")))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[0].bestE1rmKg", v -> v.assertThat().isNotNull());
    }

    record BigDecimalPair(java.math.BigDecimal pecho, java.math.BigDecimal triceps) {
    }

    private MvcTestResult put(UUID id, String body) {
        return mvc.put().uri("/api/sessions/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }

    private long exerciseId(String name) {
        return jdbc.sql("SELECT id FROM exercise WHERE name = :n").param("n", name).query(Long.class).single();
    }

    private int countSets(UUID sessionId) {
        return jdbc.sql("""
                SELECT count(*) FROM exercise_set s
                JOIN session_exercise se ON se.id = s.session_exercise_id
                WHERE se.session_id = :id
                """).param("id", sessionId).query(Integer.class).single();
    }

    private static String session(UUID id, UUID entry, long exerciseId, UUID set1, UUID set2, int reps) {
        return """
                {
                  "id": "%s",
                  "label": "Empuje",
                  "startedAt": "2026-12-07T17:30:00Z",
                  "exercises": [{
                    "id": "%s",
                    "exerciseId": %d,
                    "sets": [
                      {"id": "%s", "setType": "calentamiento", "weightKg": 40, "reps": 10},
                      {"id": "%s", "setType": "efectiva", "weightKg": 60, "reps": %d, "rir": 2,
                       "rawInput": "60-%d r2"}
                    ]
                  }]
                }
                """.formatted(id, entry, exerciseId, set1, set2, reps, reps);
    }
}
