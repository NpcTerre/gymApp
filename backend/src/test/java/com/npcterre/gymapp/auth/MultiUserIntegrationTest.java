package com.npcterre.gymapp.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.UUID;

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

/**
 * Varias cuentas: el propietario crea la de un compañero, que entra con su
 * usuario y contraseña y sólo ve (y toca) lo suyo, y viceversa.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MultiUserIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    AuthTokens tokens;

    @Autowired
    JdbcClient jdbc;

    @Test
    void ownerCreatesAnAccountAndEachOneOnlySeesTheirOwnData() {
        Cookie owner = ownerCookie();
        String username = "compa" + (System.nanoTime() % 100000);

        assertThat(post("/api/users", owner, """
                {"username": "%s", "displayName": "Compañero", "password": "clave-segura-1"}
                """.formatted(username.toUpperCase())))
            .hasStatus(HttpStatus.CREATED)
            .bodyJson().hasPathSatisfying("$.username", v -> v.assertThat().isEqualTo(username));
        assertThat(mvc.get().uri("/api/users").cookie(owner)).hasStatusOk()
            .bodyJson().hasPathSatisfying("$[*].username", v -> v.assertThat().asArray().contains(username));

        // El compañero entra (sin distinguir mayúsculas en el usuario)
        MvcTestResult login = login(" " + username.toUpperCase() + " ", "clave-segura-1", "10.1.0.1");
        assertThat(login).hasStatusOk().bodyJson()
            .hasPathSatisfying("$.username", v -> v.assertThat().isEqualTo(username))
            .hasPathSatisfying("$.displayName", v -> v.assertThat().isEqualTo("Compañero"))
            .hasPathSatisfying("$.admin", v -> v.assertThat().isEqualTo(false));
        Cookie mate = login.getResponse().getCookie(AuthTokens.COOKIE);
        assertThat(mvc.get().uri("/api/auth/me").cookie(mate)).hasStatusOk()
            .bodyJson().hasPathSatisfying("$.username", v -> v.assertThat().isEqualTo(username));
        assertThat(mvc.get().uri("/api/auth/me").cookie(owner)).hasStatusOk()
            .bodyJson().hasPathSatisfying("$.admin", v -> v.assertThat().isEqualTo(true));

        // Cada uno guarda una sesión y una medida
        UUID ownerSession = UUID.randomUUID();
        UUID mateSession = UUID.randomUUID();
        assertThat(putSession(ownerSession, owner)).hasStatusOk();
        assertThat(putSession(mateSession, mate)).hasStatusOk();
        String day = LocalDate.now().minusDays(3).toString();
        assertThat(mvc.put().uri("/api/body/measurements/{d}", day).cookie(mate)
                .contentType(MediaType.APPLICATION_JSON).content("{\"weightKg\": 70.5}")).hasStatusOk();

        // ...y sólo ve lo suyo
        assertThat(mvc.get().uri("/api/sessions").cookie(mate)).hasStatusOk().bodyJson()
            .hasPathSatisfying("$[*].id", v -> v.assertThat().asArray()
                .contains(mateSession.toString()).doesNotContain(ownerSession.toString()));
        assertThat(mvc.get().uri("/api/sessions").cookie(owner)).hasStatusOk().bodyJson()
            .hasPathSatisfying("$[*].id", v -> v.assertThat().asArray()
                .contains(ownerSession.toString()).doesNotContain(mateSession.toString()));
        assertThat(mvc.get().uri("/api/sessions/{id}", ownerSession).cookie(mate)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(putSession(ownerSession, mate)).hasStatus(HttpStatus.NOT_FOUND);   // no puede pisarla
        mvc.delete().uri("/api/sessions/{id}", ownerSession).cookie(mate).exchange();  // ni borrarla
        assertThat(mvc.get().uri("/api/sessions/{id}", ownerSession).cookie(owner)).hasStatusOk();
        assertThat(mvc.get().uri("/api/body/measurements").cookie(owner)).hasStatusOk().bodyJson()
            .hasPathSatisfying("$[*].weightKg", v -> v.assertThat().asArray().doesNotContain(70.5));

        // El compañero no gestiona cuentas
        assertThat(mvc.get().uri("/api/users").cookie(mate)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post("/api/users", mate, "{\"username\": \"intruso\", \"password\": \"clave-segura-1\"}"))
            .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void eachUserCanDeleteTheirOwnWorkouts() {
        Cookie owner = ownerCookie();
        UUID session = UUID.randomUUID();
        assertThat(putSession(session, owner)).hasStatusOk();

        assertThat(mvc.delete().uri("/api/sessions/{id}", session).cookie(owner)).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(mvc.get().uri("/api/sessions/{id}", session).cookie(owner)).hasStatus(HttpStatus.NOT_FOUND);
        // se van también sus ejercicios y series
        assertThat(jdbc.sql("SELECT count(*) FROM session_exercise WHERE session_id = :id")
            .param("id", session).query(Long.class).single()).isZero();
        // repetir el borrado (la cola offline puede reenviarlo) no da error
        assertThat(mvc.delete().uri("/api/sessions/{id}", session).cookie(owner)).hasStatus(HttpStatus.NO_CONTENT);
    }

    @Test
    void invalidOrDuplicateAccountsAreRejected() {
        Cookie owner = ownerCookie();
        assertThat(post("/api/users", owner, "{\"username\": \"test\", \"password\": \"clave-segura-1\"}"))
            .hasStatus(HttpStatus.BAD_REQUEST);   // es el usuario del propietario
        assertThat(post("/api/users", owner, "{\"username\": \"con espacio\", \"password\": \"clave-segura-1\"}"))
            .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/users", owner, "{\"username\": \"corta\", \"password\": \"1234\"}"))
            .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/users", owner, "{\"username\": \"repetido\", \"password\": \"clave-segura-1\"}"))
            .hasStatus(HttpStatus.CREATED);
        assertThat(post("/api/users", owner, "{\"username\": \"Repetido\", \"password\": \"clave-segura-2\"}"))
            .hasStatus(HttpStatus.BAD_REQUEST)
            .bodyJson().hasPathSatisfying("$.message", v -> v.assertThat().isEqualTo("Ese usuario ya existe"));
    }

    @Test
    void passwordsCanBeChangedByTheUserAndResetByTheOwner() {
        Cookie owner = ownerCookie();
        MvcTestResult created = post("/api/users", owner, "{\"username\": \"olvidadizo\", \"password\": \"primera-clave\"}");
        assertThat(created).hasStatus(HttpStatus.CREATED);
        UUID id = jdbc.sql("SELECT id FROM app_user WHERE username = 'olvidadizo'").query(UUID.class).single();

        Cookie mate = login("olvidadizo", "primera-clave", "10.1.0.2").getResponse().getCookie(AuthTokens.COOKIE);
        assertThat(post("/api/auth/password", mate, "{\"currentPassword\": \"mal\", \"newPassword\": \"segunda-clave\"}"))
            .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(post("/api/auth/password", mate, "{\"currentPassword\": \"primera-clave\", \"newPassword\": \"segunda-clave\"}"))
            .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(login("olvidadizo", "primera-clave", "10.1.0.2")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(login("olvidadizo", "segunda-clave", "10.1.0.2")).hasStatusOk();

        assertThat(mvc.put().uri("/api/users/{id}/password", id).cookie(owner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\": \"tercera-clave\"}"))
            .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(login("olvidadizo", "tercera-clave", "10.1.0.2")).hasStatusOk();

        // La del propietario no se cambia desde la app (vive en las variables de entorno)
        assertThat(post("/api/auth/password", owner, "{\"currentPassword\": \"test-password\", \"newPassword\": \"otra-clave-1\"}"))
            .hasStatus(HttpStatus.CONFLICT);
        assertThat(login("test", "test-password", "10.1.0.3")).hasStatusOk();
    }

    private Cookie ownerCookie() {
        return new Cookie(AuthTokens.COOKIE, tokens.issueForOwner().token());
    }

    private MvcTestResult post(String uri, Cookie cookie, String json) {
        return mvc.post().uri(uri).cookie(cookie).contentType(MediaType.APPLICATION_JSON).content(json).exchange();
    }

    private MvcTestResult login(String user, String password, String ip) {
        return mvc.post().uri("/api/auth/login").with(r -> {
                r.setRemoteAddr(ip);
                return r;
            })
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(user, password))
            .exchange();
    }

    private MvcTestResult putSession(UUID id, Cookie cookie) {
        long bench = jdbc.sql("SELECT id FROM exercise WHERE name = 'Press banca con barra'").query(Long.class).single();
        String body = """
                {"id": "%s", "label": "Empuje", "startedAt": "2026-12-07T17:30:00Z",
                 "exercises": [{"id": "%s", "exerciseId": %d,
                   "sets": [{"id": "%s", "setType": "efectiva", "weightKg": 60, "reps": 8}]}]}
                """.formatted(id, UUID.randomUUID(), bench, UUID.randomUUID());
        return mvc.put().uri("/api/sessions/{id}", id).cookie(cookie)
            .contentType(MediaType.APPLICATION_JSON).content(body).exchange();
    }
}
