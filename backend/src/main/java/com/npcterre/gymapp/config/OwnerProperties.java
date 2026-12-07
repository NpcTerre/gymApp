package com.npcterre.gymapp.config;

import java.util.UUID;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Usuario en cuyo nombre actúa la API mientras no haya autenticación. */
@ConfigurationProperties("app.owner")
public record OwnerProperties(UUID id, String email, String displayName) {
}
