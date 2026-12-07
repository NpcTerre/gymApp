package com.npcterre.gymapp;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/** El perfil demo carga 12 semanas de datos ficticios y la API los sirve. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@Import({TestcontainersConfiguration.class, AsOwner.class})
class DemoProfileTest {

    @Autowired
    MockMvcTester mvc;

    @Test
    void demoCredentialsArePublicAndWork() {
        assertThat(mvc.get().uri("/api/auth/info"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.demo", v -> v.assertThat().isEqualTo(true))
            .hasPathSatisfying("$.demoUsername", v -> v.assertThat().isEqualTo("demo"));

        assertThat(mvc.post().uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"demo\",\"password\":\"demo\"}"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.demo", v -> v.assertThat().isEqualTo(true));
    }

    @Test
    void demoDataIsLoadedAndExposed() {
        assertThat(mvc.get().uri("/api/sessions").param("limit", "200"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.length()", v -> v.assertThat().asNumber().satisfies(
                    n -> assertThat(n.intValue()).isGreaterThan(40)));

        assertThat(mvc.get().uri("/api/metrics/weekly-volume").param("weeks", "12"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[0].muscleName", v -> v.assertThat().isNotNull());

        assertThat(mvc.get().uri("/api/sessions/repeat").param("label", "Pierna"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.exercises.length()", v -> v.assertThat().isEqualTo(5));

        // pesajes 3 veces por semana durante 12 semanas y cinta métrica cada dos
        assertThat(mvc.get().uri("/api/body/measurements").param("days", "120"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.length()", v -> v.assertThat().isEqualTo(36))
            .hasPathSatisfying("$[?(@.waistCm > 0)].waistCm", v -> v.assertThat().asArray().hasSize(6));

        assertThat(mvc.get().uri("/api/body/relative-strength").param("weeks", "12"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$[0].ratio", v -> v.assertThat().isNotNull());
    }
}
