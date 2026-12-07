package com.npcterre.gymapp.config;

import java.util.UUID;

import org.springframework.stereotype.Component;

/**
 * Punto único para saber en nombre de quién actúa la API. La app es de un solo
 * usuario: el login (paquete {@code auth}) decide si la petición puede entrar,
 * y una vez dentro siempre se actúa como el propietario configurado. Si algún
 * día hubiera varios usuarios, se leería el {@code sub} del JWT aquí.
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
