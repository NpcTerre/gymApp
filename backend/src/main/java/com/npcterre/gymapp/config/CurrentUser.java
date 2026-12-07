package com.npcterre.gymapp.config;

import java.util.UUID;

import org.springframework.stereotype.Component;

/**
 * Punto único para saber quién hace la petición. Hoy devuelve el propietario
 * configurado; cuando se añada login (fase de despliegue) sólo cambia esta clase.
 */
@Component
public class CurrentUser {

    private final OwnerProperties owner;

    public CurrentUser(OwnerProperties owner) {
        this.owner = owner;
    }

    public UUID id() {
        return owner.id();
    }
}
