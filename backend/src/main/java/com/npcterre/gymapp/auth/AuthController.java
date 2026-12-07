package com.npcterre.gymapp.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.npcterre.gymapp.config.OwnerProperties;

@RestController
@RequestMapping("/api/auth")
class AuthController {

    record LoginRequest(@NotNull @Size(max = 100) String username, @NotNull @Size(max = 200) String password) {
    }

    record SessionInfo(String username, String displayName, boolean demo, Instant expiresAt) {
    }

    /** Público: lo que la pantalla de login necesita saber antes de entrar. */
    record PublicInfo(boolean demo, String demoUsername, String demoPassword) {
    }

    private final AuthProperties props;
    private final OwnerProperties owner;
    private final AuthTokens tokens;
    private final BCryptPasswordEncoder encoder;
    private final LoginThrottle throttle;

    AuthController(AuthProperties props, OwnerProperties owner, AuthTokens tokens,
                   BCryptPasswordEncoder encoder, LoginThrottle throttle) {
        this.props = props;
        this.owner = owner;
        this.tokens = tokens;
        this.encoder = encoder;
        this.throttle = throttle;
    }

    @GetMapping("/info")
    PublicInfo info() {
        // En la demo las credenciales son públicas a propósito (datos ficticios)
        return props.demo() ? new PublicInfo(true, props.username(), "demo") : new PublicInfo(false, null, null);
    }

    @PostMapping("/login")
    ResponseEntity<?> login(@Valid @RequestBody LoginRequest body, HttpServletRequest request) {
        String client = request.getRemoteAddr();
        long wait = throttle.retryAfterSeconds(client);
        if (wait > 0) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(wait))
                .body(new Error("Demasiados intentos. Prueba de nuevo en " + Math.ceilDiv(wait, 60) + " min."));
        }
        // Se comprueba siempre la contraseña, aunque el usuario no coincida, para
        // que el tiempo de respuesta no revele si el usuario existe.
        boolean passwordOk = encoder.matches(body.password(), props.passwordHash());
        boolean userOk = MessageDigest.isEqual(
                body.username().trim().getBytes(StandardCharsets.UTF_8),
                props.username().getBytes(StandardCharsets.UTF_8));
        if (!(passwordOk && userOk)) {
            throttle.recordFailure(client);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new Error("Usuario o contraseña incorrectos"));
        }
        throttle.recordSuccess(client);
        AuthTokens.Issued issued = tokens.issue();
        return ResponseEntity.ok()
            .header(HttpHeaders.SET_COOKIE, tokens.cookie(issued).toString())
            .body(sessionInfo(issued.expiresAt()));
    }

    /** Quién soy. Si el token tiene más de un día, se renueva: mientras uses la app, no caduca. */
    @GetMapping("/me")
    ResponseEntity<SessionInfo> me(@AuthenticationPrincipal Jwt jwt) {
        if (tokens.shouldRenew(jwt.getIssuedAt())) {
            AuthTokens.Issued issued = tokens.issue();
            return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, tokens.cookie(issued).toString())
                .body(sessionInfo(issued.expiresAt()));
        }
        return ResponseEntity.ok(sessionInfo(jwt.getExpiresAt()));
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout() {
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, tokens.clearCookie().toString()).build();
    }

    private SessionInfo sessionInfo(Instant expiresAt) {
        return new SessionInfo(props.username(), owner.displayName(), props.demo(), expiresAt);
    }

    record Error(String message) {
    }
}
