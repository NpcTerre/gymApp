package com.npcterre.gymapp.config;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Crea el usuario propietario si no existe. Sus datos vienen de la
 * configuración (variables de entorno), no de una migración, para que
 * nada personal acabe en el repositorio.
 */
@Component
class OwnerUserInitializer implements ApplicationRunner {

    private final JdbcClient jdbc;
    private final OwnerProperties owner;

    OwnerUserInitializer(JdbcClient jdbc, OwnerProperties owner) {
        this.jdbc = jdbc;
        this.owner = owner;
    }

    @Override
    public void run(ApplicationArguments args) {
        jdbc.sql("""
                INSERT INTO app_user (id, email, display_name)
                VALUES (:id, :email, :name)
                ON CONFLICT (id) DO NOTHING
                """)
            .param("id", owner.id())
            .param("email", owner.email())
            .param("name", owner.displayName())
            .update();
    }
}
