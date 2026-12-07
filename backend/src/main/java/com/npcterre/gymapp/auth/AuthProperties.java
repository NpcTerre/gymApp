package com.npcterre.gymapp.auth;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Credenciales del único usuario de la app. Vienen de variables de entorno
 * (APP_AUTH_*), nunca del repositorio.
 *
 * @param username      nombre de usuario para entrar
 * @param passwordHash  hash BCrypt de la contraseña (nunca la contraseña en claro)
 * @param jwtSecret     clave HMAC para firmar los tokens, en Base64 (32 bytes o más)
 * @param tokenTtl      cuánto dura la sesión sin abrir la app (se renueva al usarla)
 * @param cookieSecure  cookie sólo por HTTPS (desactivar sólo en desarrollo local)
 * @param demo          demo pública: la pantalla de login muestra las credenciales de prueba
 */
@ConfigurationProperties("app.auth")
public record AuthProperties(
        String username,
        String passwordHash,
        String jwtSecret,
        @DefaultValue("60d") Duration tokenTtl,
        @DefaultValue("true") boolean cookieSecure,
        @DefaultValue("false") boolean demo) {
}
