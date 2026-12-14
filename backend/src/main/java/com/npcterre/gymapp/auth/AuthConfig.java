package com.npcterre.gymapp.auth;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.util.StringUtils;

/**
 * Claves y codificadores. Si falta algo obligatorio, la app no arranca y dice
 * qué variable falta: mejor eso que desplegar una API abierta por descuido.
 */
@Configuration
class AuthConfig {

    static final String ISSUER = "gymapp";
    private static final Logger log = LoggerFactory.getLogger(AuthConfig.class);

    @Bean
    SecretKey jwtKey(AuthProperties props) {
        if (!StringUtils.hasText(props.username())) {
            throw new IllegalStateException("Falta APP_AUTH_USERNAME (usuario para entrar). Ver docs/despliegue.md");
        }
        String hash = props.passwordHash();
        if (hash == null || !hash.matches("^\\$2[aby]?\\$\\d{2}\\$[./A-Za-z0-9]{53}$")) {
            throw new IllegalStateException(
                    "APP_AUTH_PASSWORD_HASH no es un hash BCrypt válido ($2a$/$2b$/$2y$...). Ver docs/despliegue.md");
        }
        if (!StringUtils.hasText(props.jwtSecret())) {
            if (props.demo()) {
                // En la demo da igual que las sesiones caduquen al reiniciar
                log.info("Demo sin APP_AUTH_JWT_SECRET: se genera una clave aleatoria en memoria");
                byte[] random = new byte[32];
                new SecureRandom().nextBytes(random);
                return new SecretKeySpec(random, "HmacSHA256");
            }
            throw new IllegalStateException(
                    "Falta APP_AUTH_JWT_SECRET (genera una con: openssl rand -base64 48). Ver docs/despliegue.md");
        }
        byte[] secret;
        try {
            secret = Base64.getDecoder().decode(props.jwtSecret().trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("APP_AUTH_JWT_SECRET debe ir en Base64 (openssl rand -base64 48)", e);
        }
        if (secret.length < 32) {
            throw new IllegalStateException("APP_AUTH_JWT_SECRET es demasiado corta: hacen falta 32 bytes o más");
        }
        if (!props.cookieSecure()) {
            log.warn("app.auth.cookie-secure=false: la cookie de sesión viaja también por HTTP. Sólo para desarrollo local");
        }
        return new SecretKeySpec(secret, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtKey) {
        return NimbusJwtEncoder.withSecretKey(jwtKey).algorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
        // Además de firma, fecha y emisor: el sub tiene que ser el id (UUID) de una cuenta
        OAuth2TokenValidator<Jwt> subjectIsUserId = jwt -> {
            try {
                UUID.fromString(jwt.getSubject());
                return OAuth2TokenValidatorResult.success();
            } catch (RuntimeException e) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "sub no es un id de usuario", null));
            }
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER), subjectIsUserId));
        return decoder;
    }

    @Bean
    BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
