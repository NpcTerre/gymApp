package com.npcterre.gymapp.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * La demo pública deja apuntar series a cualquiera. Para que nadie la deje
 * llena de basura, al arrancar se regeneran los datos ficticios con el mismo
 * script que usa Flyway. En el plan gratuito el servidor se duerme tras 15
 * minutos sin visitas, así que cada visitante "nuevo" la ve limpia.
 */
@Component
@Profile("demo")
class DemoDataReset implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataReset.class);
    private final JdbcTemplate jdbc;

    DemoDataReset(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        String script = new ClassPathResource("db/demo/R__datos_demo.sql").getContentAsString(StandardCharsets.UTF_8);
        // El driver de PostgreSQL acepta varias sentencias (y bloques DO $$) en una sola llamada
        jdbc.execute(script);
        log.info("Datos de la demo regenerados");
    }
}
