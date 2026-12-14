package com.npcterre.gymapp.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import com.npcterre.gymapp.config.OwnerProperties;

/**
 * Emite el token de sesión: un JWT firmado (HS256) que va en una cookie
 * HttpOnly, así el JavaScript de la página no puede leerlo (protege de XSS) y
 * el navegador lo manda solo, también en los reintentos de la cola offline.
 * Es "stateless": sobrevive a que el servidor se duerma y se reinicie.
 */
@Component
public class AuthTokens {

    public static final String COOKIE = "gymapp_session";
    /** Si el token tiene más de esto, /api/auth/me lo renueva (sesión deslizante). */
    static final Duration RENEW_AFTER = Duration.ofDays(1);

    private final JwtEncoder encoder;
    private final AuthProperties props;
    private final OwnerProperties owner;
    private final Clock clock;

    AuthTokens(JwtEncoder encoder, AuthProperties props, OwnerProperties owner) {
        this.encoder = encoder;
        this.props = props;
        this.owner = owner;
        this.clock = Clock.systemUTC();
    }

    /** Token del propietario (el usuario de las variables de entorno). */
    public Issued issueForOwner() {
        return issue(owner.id(), props.username());
    }

    public record Issued(String token, Instant expiresAt) {
    }

    /** El {@code sub} es el id de la cuenta: con él se separan los datos de cada usuario. */
    public Issued issue(UUID userId, String username) {
        Instant now = clock.instant();
        Instant exp = now.plus(props.tokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer(AuthConfig.ISSUER)
            .subject(userId.toString())
            .claim("username", username)
            .issuedAt(now)
            .expiresAt(exp)
            .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue();
        return new Issued(token, exp);
    }

    public ResponseCookie cookie(Issued issued) {
        return base(issued.token()).maxAge(props.tokenTtl()).build();
    }

    public ResponseCookie clearCookie() {
        return base("").maxAge(0).build();
    }

    boolean shouldRenew(Instant issuedAt) {
        return issuedAt == null || issuedAt.plus(RENEW_AFTER).isBefore(clock.instant());
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(COOKIE, value)
            .httpOnly(true)
            .secure(props.cookieSecure())
            // Strict: el navegador no la manda en peticiones que vienen de otra web (CSRF)
            .sameSite("Strict")
            .path("/api");
    }
}
