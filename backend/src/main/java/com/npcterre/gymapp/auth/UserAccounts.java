package com.npcterre.gymapp.auth;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Cuentas que crea el propietario para otras personas (un compañero de
 * gimnasio). Cada una tiene su usuario y su contraseña (sólo el hash BCrypt)
 * en {@code app_user}; sus datos quedan separados porque todo se guarda y se
 * consulta por {@code user_id}. El propietario no está aquí: entra con las
 * variables de entorno, como antes.
 */
@Service
public class UserAccounts {

    static final int MIN_PASSWORD = 8;
    private static final String USERNAME = "^[a-z0-9._-]{3,30}$";

    public record Account(UUID id, String username, String displayName, Instant createdAt) {
    }

    record Credentials(UUID id, String username, String displayName, String passwordHash) {
    }

    /** Dato de entrada no válido: el mensaje se enseña tal cual en la app. */
    public static class InvalidAccount extends RuntimeException {
        InvalidAccount(String message) {
            super(message);
        }
    }

    private final JdbcClient jdbc;
    private final BCryptPasswordEncoder encoder;
    private final AuthProperties props;

    UserAccounts(JdbcClient jdbc, BCryptPasswordEncoder encoder, AuthProperties props) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.props = props;
    }

    static String normalize(String username) {
        return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    }

    Optional<Credentials> credentials(String username) {
        return jdbc.sql("SELECT id, username, display_name, password_hash FROM app_user WHERE username = :u")
            .param("u", normalize(username))
            .query((rs, i) -> new Credentials(rs.getObject("id", UUID.class), rs.getString("username"),
                    rs.getString("display_name"), rs.getString("password_hash")))
            .optional();
    }

    Optional<Account> find(UUID id) {
        return jdbc.sql("SELECT id, username, display_name, created_at FROM app_user WHERE id = :id AND username IS NOT NULL")
            .param("id", id)
            .query((rs, i) -> account(rs.getObject("id", UUID.class), rs.getString("username"),
                    rs.getString("display_name"), rs.getTimestamp("created_at").toInstant()))
            .optional();
    }

    public List<Account> list() {
        return jdbc.sql("SELECT id, username, display_name, created_at FROM app_user WHERE username IS NOT NULL ORDER BY created_at")
            .query((rs, i) -> account(rs.getObject("id", UUID.class), rs.getString("username"),
                    rs.getString("display_name"), rs.getTimestamp("created_at").toInstant()))
            .list();
    }

    public Account create(String username, String displayName, String password) {
        String name = normalize(username);
        if (!name.matches(USERNAME)) {
            throw new InvalidAccount("El usuario debe tener de 3 a 30 caracteres: letras sin tilde, números, punto, guion o guion bajo");
        }
        if (name.equals(normalize(props.username()))) {
            throw new InvalidAccount("Ese usuario ya existe");
        }
        checkPassword(password);
        String shown = StringUtils.hasText(displayName) ? displayName.strip() : name;
        if (shown.length() > 60) {
            throw new InvalidAccount("El nombre es demasiado largo (máx. 60)");
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("""
                    INSERT INTO app_user (id, display_name, username, password_hash)
                    VALUES (:id, :name, :username, :hash)
                    """)
                .param("id", id)
                .param("name", shown)
                .param("username", name)
                .param("hash", encoder.encode(password))
                .update();
        } catch (DuplicateKeyException e) {
            throw new InvalidAccount("Ese usuario ya existe");
        }
        return find(id).orElseThrow();
    }

    /** El propietario pone una contraseña nueva (p. ej. si el compañero la olvida). */
    public boolean resetPassword(UUID id, String password) {
        checkPassword(password);
        return setHash(id, encoder.encode(password));
    }

    /** Cada cuenta puede cambiar su propia contraseña sabiendo la actual. */
    public boolean changePassword(UUID id, String current, String next) {
        String hash = jdbc.sql("SELECT password_hash FROM app_user WHERE id = :id AND username IS NOT NULL")
            .param("id", id).query(String.class).optional().orElse(null);
        if (hash == null || current == null || !encoder.matches(current, hash)) {
            return false;
        }
        checkPassword(next);
        return setHash(id, encoder.encode(next));
    }

    private boolean setHash(UUID id, String hash) {
        return jdbc.sql("UPDATE app_user SET password_hash = :hash WHERE id = :id AND username IS NOT NULL")
            .param("hash", hash).param("id", id).update() == 1;
    }

    private static void checkPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD) {
            throw new InvalidAccount("La contraseña debe tener al menos " + MIN_PASSWORD + " caracteres");
        }
        if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            // BCrypt sólo usa los primeros 72 bytes
            throw new InvalidAccount("La contraseña es demasiado larga (máx. 72)");
        }
    }

    private static Account account(UUID id, String username, String displayName, Instant createdAt) {
        return new Account(id, username, displayName, createdAt);
    }
}
