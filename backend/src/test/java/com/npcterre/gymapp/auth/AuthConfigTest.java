package com.npcterre.gymapp.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/** Sin credenciales bien configuradas la app no arranca (mejor que una API abierta). */
class AuthConfigTest {

    static final String HASH = "$2a$10$cr4Yjei4t3qBJE06dsqpfe22ck0UdgBsPHe6fn6WjLZftsoYejPLi";
    static final String SECRET = "dGVzdC1zb2xvLXBhcmEtbG9zLXRlc3RzLWRlLWd5bWFwcC1uby11c2FyLWVuLXByb2R1Y2Npb24=";

    AuthConfig config = new AuthConfig();

    static AuthProperties props(String user, String hash, String secret, boolean demo) {
        return new AuthProperties(user, hash, secret, Duration.ofDays(60), true, demo);
    }

    @Test
    void validConfigurationProducesAKey() {
        assertThat(config.jwtKey(props("daniel", HASH, SECRET, false)).getEncoded()).hasSizeGreaterThanOrEqualTo(32);
    }

    @Test
    void missingOrWeakSettingsStopTheApp() {
        assertThatThrownBy(() -> config.jwtKey(props("", HASH, SECRET, false))).hasMessageContaining("APP_AUTH_USERNAME");
        assertThatThrownBy(() -> config.jwtKey(props("daniel", "contraseña", SECRET, false)))
            .hasMessageContaining("APP_AUTH_PASSWORD_HASH");
        assertThatThrownBy(() -> config.jwtKey(props("daniel", HASH, "", false))).hasMessageContaining("APP_AUTH_JWT_SECRET");
        assertThatThrownBy(() -> config.jwtKey(props("daniel", HASH, "c2hvcnQ=", false))).hasMessageContaining("corta");
        assertThatThrownBy(() -> config.jwtKey(props("daniel", HASH, "no es base64!", false))).hasMessageContaining("Base64");
    }

    @Test
    void demoGeneratesARandomKeyWhenNoneIsGiven() {
        assertThat(config.jwtKey(props("demo", HASH, null, true)).getEncoded()).hasSize(32);
    }

    @Test
    void htpasswdStyleHashesAreAccepted() {
        assertThat(config.jwtKey(props("daniel", HASH.replace("$2a$", "$2y$"), SECRET, false))).isNotNull();
    }
}
