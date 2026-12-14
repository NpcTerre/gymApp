package com.npcterre.gymapp.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.npcterre.gymapp.TestcontainersConfiguration;
import com.npcterre.gymapp.config.OwnerProperties;

/** Login, cookie de sesión y que nada de la API se pueda usar sin ella. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthIntegrationTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    JwtEncoder encoder;

    @Autowired
    OwnerProperties owner;

    @Test
    void apiRequiresLogin() {
        assertThat(mvc.get().uri("/api/sessions")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/exercises/catalog")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.put().uri("/api/sessions/{id}", "6b1e0000-0000-4000-8000-000000000001")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/auth/me")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void publicInfoDoesNotRevealCredentials() {
        assertThat(mvc.get().uri("/api/auth/info"))
            .hasStatusOk()
            .bodyJson()
            .hasPathSatisfying("$.demo", v -> v.assertThat().isEqualTo(false))
            .hasPathSatisfying("$.demoPassword", v -> v.assertThat().isNull());
    }

    @Test
    void loginSetsHardenedCookieThatOpensTheApi() {
        MvcTestResult login = login("test", "test-password", "10.0.0.1");
        assertThat(login).hasStatusOk()
            .bodyJson().hasPathSatisfying("$.username", v -> v.assertThat().isEqualTo("test"));

        String setCookie = login.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
            .startsWith(AuthTokens.COOKIE + "=")
            .contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api", "Max-Age=");

        Cookie cookie = login.getResponse().getCookie(AuthTokens.COOKIE);
        assertThat(mvc.get().uri("/api/sessions").cookie(cookie)).hasStatusOk();
        assertThat(mvc.get().uri("/api/auth/me").cookie(cookie))
            .hasStatusOk()
            .bodyJson().hasPathSatisfying("$.username", v -> v.assertThat().isEqualTo("test"));

        // El importador de notas manda el mismo token en la cabecera Authorization
        assertThat(mvc.get().uri("/api/sessions").header(HttpHeaders.AUTHORIZATION, "Bearer " + cookie.getValue()))
            .hasStatusOk();
    }

    @Test
    void wrongCredentialsAreRejected() {
        assertThat(login("test", "otra", "10.0.0.2")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(login("otro", "test-password", "10.0.0.2")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(login("test", "otra", "10.0.0.2").getResponse().getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void tooManyFailuresFromOneClientAreThrottled() {
        for (int i = 0; i < LoginThrottle.PER_CLIENT; i++) {
            assertThat(login("test", "mal-" + i, "10.0.0.3")).hasStatus(HttpStatus.UNAUTHORIZED);
        }
        MvcTestResult blocked = login("test", "test-password", "10.0.0.3");
        assertThat(blocked).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(blocked.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isNotBlank();
        // otra IP no queda bloqueada
        assertThat(login("test", "test-password", "10.0.0.4")).hasStatusOk();
    }

    @Test
    void forgedExpiredOrTamperedTokensAreRejected() {
        Instant now = Instant.now();
        String expired = token(now.minus(10, ChronoUnit.DAYS), now.minus(1, ChronoUnit.DAYS), "gymapp");
        String otherIssuer = token(now, now.plus(1, ChronoUnit.DAYS), "otra-app");
        String valid = token(now, now.plus(1, ChronoUnit.DAYS), "gymapp");
        String tampered = valid.substring(0, valid.length() - 3) + (valid.endsWith("AAA") ? "BBB" : "AAA");
        String unsigned = valid.substring(0, valid.lastIndexOf('.') + 1);
        String notAUser = token(now, now.plus(1, ChronoUnit.DAYS), "gymapp", "x");

        assertThat(mvc.get().uri("/api/sessions").cookie(new Cookie(AuthTokens.COOKIE, valid))).hasStatusOk();
        for (String bad : new String[] {expired, otherIssuer, tampered, unsigned, notAUser, "basura"}) {
            assertThat(mvc.get().uri("/api/sessions").cookie(new Cookie(AuthTokens.COOKIE, bad)))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void staleCookieDoesNotBlockLoggingInAgain() {
        Cookie stale = new Cookie(AuthTokens.COOKIE, "caducada");
        assertThat(mvc.post().uri("/api/auth/login").cookie(stale).with(fromIp("10.0.0.5"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"test\",\"password\":\"test-password\"}"))
            .hasStatusOk();
        assertThat(mvc.get().uri("/api/auth/info").cookie(stale)).hasStatusOk();
    }

    @Test
    void meRenewsOldTokensAndLogoutClearsTheCookie() {
        Instant now = Instant.now();
        String old = token(now.minus(3, ChronoUnit.DAYS), now.plus(10, ChronoUnit.DAYS), "gymapp");
        MvcTestResult me = mvc.get().uri("/api/auth/me").cookie(new Cookie(AuthTokens.COOKIE, old)).exchange();
        assertThat(me).hasStatusOk();
        assertThat(me.getResponse().getCookie(AuthTokens.COOKIE).getValue()).isNotEqualTo(old);

        MvcTestResult logout = mvc.post().uri("/api/auth/logout").exchange();
        assertThat(logout).hasStatus(HttpStatus.NO_CONTENT);
        assertThat(logout.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
    }

    @Test
    void securityHeadersAreSent() {
        MvcTestResult r = mvc.get().uri("/api/auth/info").exchange();
        assertThat(r.getResponse().getHeader("Content-Security-Policy")).contains("default-src 'self'", "frame-ancestors 'none'");
        assertThat(r.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    private MvcTestResult login(String user, String password, String ip) {
        return mvc.post().uri("/api/auth/login").with(fromIp(ip))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(user, password))
            .exchange();
    }

    private static RequestPostProcessor fromIp(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private String token(Instant issuedAt, Instant expiresAt, String issuer) {
        return token(issuedAt, expiresAt, issuer, owner.id().toString());
    }

    private String token(Instant issuedAt, Instant expiresAt, String issuer, String subject) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(issuer).subject(subject).issuedAt(issuedAt).expiresAt(expiresAt).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue();
    }
}
