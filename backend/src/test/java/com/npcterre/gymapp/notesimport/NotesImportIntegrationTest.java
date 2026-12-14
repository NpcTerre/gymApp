package com.npcterre.gymapp.notesimport;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;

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

import com.npcterre.gymapp.TestcontainersConfiguration;
import com.npcterre.gymapp.auth.AuthTokens;

/**
 * Un compañero importa sus notas desde la app: vista previa, nombres elegidos,
 * guardado en su cuenta (no en la del propietario), reimportar sin duplicar y deshacer.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NotesImportIntegrationTest {

    private static final String NOTES = """
            Día 1 02/02/2026: Pierna (Cuádriceps)

            Sentadilla (Barra o Multipower): 3 series x 6-10 reps.
            - Registro: primera serie 10 reps con 60kg, segunda serie 8 reps con 70kg
            Cosa rara: 3 series x 10 reps.
            - Registro: 20kg y 10 reps en las 3 series
            Curl femoral: 3 series x 10-12 reps.
            - Registro: 30kg primera serie

            4/2/2026 Torso
            Press plano 50-10/55-8
            Remo con barra 3x10@50
            """;

    @Autowired
    MockMvcTester mvc;

    @Autowired
    AuthTokens tokens;

    @Autowired
    JdbcClient jdbc;

    @Test
    void aMateImportsTheirNotesIntoTheirOwnAccount() {
        Cookie mate = mateCookie();
        String notes = "[{\"name\": \"notas\", \"text\": %s}]".formatted(json(NOTES));

        // Vista previa: no guarda nada
        assertThat(post("/api/import/notes/preview", mate, "{\"notes\": %s}".formatted(notes)))
            .hasStatusOk().bodyJson()
            .hasPathSatisfying("$.sessions.length()", v -> v.assertThat().isEqualTo(2))
            .hasPathSatisfying("$.sessions[0].label", v -> v.assertThat().isEqualTo("Pierna"))
            .hasPathSatisfying("$.sessions[0].exercises[0].sets.length()", v -> v.assertThat().isEqualTo(2))
            .hasPathSatisfying("$.sessions[0].exercises[0].sets[0].weightKg", v -> v.assertThat().isEqualTo(60))
            .hasPathSatisfying("$.names[?(@.text == 'press plano')].exerciseId",
                    v -> v.assertThat().asArray().containsExactly((int) exerciseId("Press banca con barra")))
            .hasPathSatisfying("$.names[?(@.text == 'cosa rara')].exerciseId",
                    v -> v.assertThat().asArray().containsExactly((Object) null))
            .hasPathSatisfying("$.needsYear", v -> v.assertThat().isEqualTo(false))
            .hasPathSatisfying("$.existing", v -> v.assertThat().isEqualTo(0));
        assertThat(countSessions(mate)).isZero();

        // Importar: "sentadilla" se asigna a mano (se aprende como alias), "cosa rara" se ignora
        String decisions = """
                [{"key": "|sentadilla", "exerciseId": %d},
                 {"key": "|cosa rara", "ignore": true},
                 {"key": "|curl femoral", "exerciseId": %d},
                 {"key": "|press plano", "exerciseId": %d},
                 {"key": "|remo con barra", "exerciseId": %d}]
                """.formatted(exerciseId("Sentadilla en multipower"), exerciseId("Curl femoral tumbado"),
                    exerciseId("Press banca con barra"), exerciseId("Remo con barra"));
        String body = "{\"notes\": %s, \"decisions\": %s, \"zone\": \"Europe/Madrid\"}".formatted(notes, decisions);
        assertThat(post("/api/import/notes", mate, body)).hasStatusOk().bodyJson()
            .hasPathSatisfying("$.sessions", v -> v.assertThat().isEqualTo(2))
            .hasPathSatisfying("$.sets", v -> v.assertThat().isEqualTo(7))
            .hasPathSatisfying("$.ignored", v -> v.assertThat().isEqualTo(1))
            .hasPathSatisfying("$.pending", v -> v.assertThat().isEqualTo(0))
            .hasPathSatisfying("$.learnedAliases", v -> v.assertThat().asArray().contains("sentadilla"));
        assertThat(countSessions(mate)).isEqualTo(2);
        assertThat(mvc.get().uri("/api/sessions").cookie(mate)).hasStatusOk().bodyJson()
            .hasPathSatisfying("$[1].startedAt", v -> v.assertThat().isEqualTo("2026-02-02T18:00:00Z"))
            .hasPathSatisfying("$[1].exercises.length()", v -> v.assertThat().isEqualTo(1)) // curl femoral sin series
            .hasPathSatisfying("$[1].notes", v -> v.assertThat().asString().startsWith(NotesImportService.MARK));
        // El alias aprendido es sólo suyo
        assertThat(mvc.get().uri("/api/exercises").param("q", "sentadilla").cookie(mate)).bodyJson()
            .hasPathSatisfying("$[0].name", v -> v.assertThat().isEqualTo("Sentadilla en multipower"));

        // Importar otra vez sustituye en lugar de duplicar
        assertThat(post("/api/import/notes", mate, body)).hasStatusOk().bodyJson()
            .hasPathSatisfying("$.replaced", v -> v.assertThat().isEqualTo(2));
        assertThat(countSessions(mate)).isEqualTo(2);

        // Una sesión apuntada desde la app no se toca al deshacer
        assertThat(mvc.put().uri("/api/sessions/{id}", "7c9e6679-7425-40de-944b-e07fc1f90ae7").cookie(mate)
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"id": "7c9e6679-7425-40de-944b-e07fc1f90ae7", "startedAt": "2026-12-01T18:00:00Z",
                     "notes": "Importada de las notas antiguas (a mano)", "exercises": []}
                    """)).hasStatusOk();
        assertThat(mvc.get().uri("/api/import/notes").cookie(mate)).bodyJson()
            .hasPathSatisfying("$.imported", v -> v.assertThat().isEqualTo(2));
        assertThat(mvc.delete().uri("/api/import/notes").cookie(mate)).hasStatusOk().bodyJson()
            .hasPathSatisfying("$.deleted", v -> v.assertThat().isEqualTo(2));
        assertThat(countSessions(mate)).isEqualTo(1);
    }

    @Test
    void reportsMissingYearsAndUnknownExercises() {
        Cookie mate = mateCookie();
        assertThat(post("/api/import/notes/preview", mate,
                "{\"notes\": [{\"text\": \"12/3\\nSentadilla 100-5\"}]}"))
            .hasStatusOk().bodyJson()
            .hasPathSatisfying("$.needsYear", v -> v.assertThat().isEqualTo(true))
            .hasPathSatisfying("$.sessions.length()", v -> v.assertThat().isEqualTo(0));
        assertThat(post("/api/import/notes/preview", mate,
                "{\"notes\": [{\"text\": \"12/3\\nSentadilla 100-5\"}], \"year\": 2025}"))
            .hasStatusOk().bodyJson()
            .hasPathSatisfying("$.sessions[0].date", v -> v.assertThat().isEqualTo("2025-03-12"));
        assertThat(post("/api/import/notes", mate, """
                {"notes": [{"text": "12/3/2025\\nSentadilla 100-5"}],
                 "decisions": [{"key": "|sentadilla", "exerciseId": 999999}]}
                """)).hasStatus(HttpStatus.BAD_REQUEST)
            .bodyJson().hasPathSatisfying("$.message", v -> v.assertThat().isEqualTo("Ejercicio desconocido"));
        assertThat(countSessions(mate)).isZero();
    }

    private Cookie mateCookie() {
        Cookie owner = new Cookie(AuthTokens.COOKIE, tokens.issueForOwner().token());
        String username = "importa" + (System.nanoTime() % 1_000_000);
        assertThat(post("/api/users", owner,
                "{\"username\": \"%s\", \"password\": \"clave-segura-1\"}".formatted(username)))
            .hasStatus(HttpStatus.CREATED);
        MvcTestResult login = mvc.post().uri("/api/auth/login").with(r -> {
                r.setRemoteAddr("10.2.0." + (System.nanoTime() % 200));
                return r;
            })
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"%s\",\"password\":\"clave-segura-1\"}".formatted(username))
            .exchange();
        assertThat(login).hasStatusOk();
        return login.getResponse().getCookie(AuthTokens.COOKIE);
    }

    private long countSessions(Cookie cookie) {
        MvcTestResult r = mvc.get().uri("/api/sessions").param("limit", "200").cookie(cookie).exchange();
        assertThat(r).hasStatusOk();
        try {
            return ((java.util.List<?>) com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$"))
                .size();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private MvcTestResult post(String uri, Cookie cookie, String json) {
        return mvc.post().uri(uri).cookie(cookie).contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private long exerciseId(String name) {
        return jdbc.sql("SELECT id FROM exercise WHERE name = :n AND owner_id IS NULL").param("n", name)
            .query(Long.class).single();
    }

    private static String json(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }
}
