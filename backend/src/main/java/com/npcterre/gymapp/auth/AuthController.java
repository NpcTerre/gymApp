package com.npcterre.gymapp.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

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

    /** {@code admin}: es el propietario y puede crear cuentas para otras personas. */
    record SessionInfo(String username, String displayName, boolean demo, boolean admin, Instant expiresAt) {
    }

    record PasswordChange(@NotNull @Size(max = 200) String currentPassword, @NotNull @Size(max = 200) String newPassword) {
    }

    /** Público: lo que la pantalla de login necesita saber antes de entrar. */
    record PublicInfo(boolean demo, String demoUsername, String demoPassword) {
    }

    private final AuthProperties props;
    private final OwnerProperties owner;
    private final AuthTokens tokens;
    private final BCryptPasswordEncoder encoder;
    private final LoginThrottle throttle;
    private final UserAccounts accounts;
    /** Hash con el que se compara cuando el usuario no existe, para tardar lo mismo. */
    private final String dummyHash;

    AuthController(AuthProperties props, OwnerProperties owner, AuthTokens tokens,
                   BCryptPasswordEncoder encoder, LoginThrottle throttle, UserAccounts accounts) {
        this.props = props;
        this.owner = owner;
        this.tokens = tokens;
        this.encoder = encoder;
        this.throttle = throttle;
        this.accounts = accounts;
        this.dummyHash = encoder.encode(UUID.randomUUID().toString());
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
        // Primero el propietario (variables de entorno); si no, las cuentas de la base de datos.
        // Se comprueba siempre una contraseña, aunque el usuario no exista, para
        // que el tiempo de respuesta no revele qué usuarios existen.
        String username = body.username().trim();
        boolean isOwner = MessageDigest.isEqual(
                UserAccounts.normalize(username).getBytes(StandardCharsets.UTF_8),
                UserAccounts.normalize(props.username()).getBytes(StandardCharsets.UTF_8));
        Optional<UserAccounts.Credentials> account = isOwner ? Optional.empty() : accounts.credentials(username);
        String hash = isOwner ? props.passwordHash() : account.map(UserAccounts.Credentials::passwordHash).orElse(dummyHash);
        boolean passwordOk = matches(body.password(), hash);
        if (!passwordOk || !(isOwner || account.isPresent())) {
            throttle.recordFailure(client);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new Error("Usuario o contraseña incorrectos"));
        }
        throttle.recordSuccess(client);
        SessionInfo who = isOwner
            ? ownerInfo(null)
            : new SessionInfo(account.get().username(), account.get().displayName(), props.demo(), false, null);
        AuthTokens.Issued issued = isOwner ? tokens.issueForOwner() : tokens.issue(account.get().id(), who.username());
        return ResponseEntity.ok()
            .header(HttpHeaders.SET_COOKIE, tokens.cookie(issued).toString())
            .body(withExpiry(who, issued.expiresAt()));
    }

    /** Quién soy. Si el token tiene más de un día, se renueva: mientras uses la app, no caduca. */
    @GetMapping("/me")
    ResponseEntity<?> me(@AuthenticationPrincipal Jwt jwt) {
        UUID id = UUID.fromString(jwt.getSubject());
        Optional<SessionInfo> who = owner.id().equals(id)
            ? Optional.of(ownerInfo(null))
            : accounts.find(id).map(a -> new SessionInfo(a.username(), a.displayName(), props.demo(), false, null));
        if (who.isEmpty()) {
            // La cuenta ya no existe (o el token es de otra instalación): a la pantalla de login
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.SET_COOKIE, tokens.clearCookie().toString()).build();
        }
        if (tokens.shouldRenew(jwt.getIssuedAt())) {
            AuthTokens.Issued issued = tokens.issue(id, who.get().username());
            return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, tokens.cookie(issued).toString())
                .body(withExpiry(who.get(), issued.expiresAt()));
        }
        return ResponseEntity.ok(withExpiry(who.get(), jwt.getExpiresAt()));
    }

    /** Cambiar la propia contraseña. La del propietario vive en Render (APP_AUTH_PASSWORD_HASH). */
    @PostMapping("/password")
    ResponseEntity<?> changePassword(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PasswordChange body) {
        UUID id = UUID.fromString(jwt.getSubject());
        if (owner.id().equals(id) || props.demo()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new Error(props.demo()
                ? "En la demo no se puede cambiar la contraseña"
                : "Tu contraseña se cambia en Render (variable APP_AUTH_PASSWORD_HASH)"));
        }
        try {
            if (!accounts.changePassword(id, body.currentPassword(), body.newPassword())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new Error("La contraseña actual no es correcta"));
            }
        } catch (UserAccounts.InvalidAccount e) {
            return ResponseEntity.badRequest().body(new Error(e.getMessage()));
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout() {
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, tokens.clearCookie().toString()).build();
    }

    private SessionInfo ownerInfo(Instant expiresAt) {
        return new SessionInfo(props.username(), owner.displayName(), props.demo(), !props.demo(), expiresAt);
    }

    private static SessionInfo withExpiry(SessionInfo info, Instant expiresAt) {
        return new SessionInfo(info.username(), info.displayName(), info.demo(), info.admin(), expiresAt);
    }

    private boolean matches(String password, String hash) {
        try {
            return encoder.matches(password, hash);
        } catch (IllegalArgumentException e) {
            // BCrypt rechaza contraseñas de más de 72 bytes
            return false;
        }
    }

    record Error(String message) {
    }
}
