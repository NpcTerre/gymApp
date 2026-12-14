package com.npcterre.gymapp.config;

import java.util.UUID;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Punto único para saber en nombre de quién actúa la API: el {@code sub} del
 * token de sesión (un UUID de {@code app_user}, comprobado al validar el JWT).
 * Todos los servicios filtran por este id, así que cada cuenta sólo ve sus datos.
 */
@Component
public class CurrentUser {

    private final OwnerProperties owner;

    public CurrentUser(OwnerProperties owner) {
        this.owner = owner;
    }

    public UUID id() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            return UUID.fromString(jwt.getSubject());
        }
        throw new AuthenticationCredentialsNotFoundException("Sin sesión");
    }

    /** El propietario (el de las variables de entorno) es quien puede crear cuentas. */
    public boolean isOwner() {
        return owner.id().equals(id());
    }
}
