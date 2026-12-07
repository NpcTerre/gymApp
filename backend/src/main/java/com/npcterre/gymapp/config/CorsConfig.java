package com.npcterre.gymapp.config;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * CORS para cuando la PWA se sirve desde otro dominio que la API. En local no
 * hace falta (Vite reenvía /api al backend), así que por defecto está vacío.
 * Ejemplo: APP_CORS_ORIGINS=https://gymapp.vercel.app
 */
@Configuration
class CorsConfig implements WebMvcConfigurer {

    private final List<String> allowedOrigins;

    CorsConfig(@Value("${app.cors.allowed-origins:}") List<String> allowedOrigins) {
        this.allowedOrigins = allowedOrigins.stream().filter(o -> !o.isBlank()).toList();
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (allowedOrigins.isEmpty()) {
            return;
        }
        registry.addMapping("/api/**")
            .allowedOrigins(allowedOrigins.toArray(String[]::new))
            .allowedMethods("GET", "POST", "PUT", "DELETE");
    }
}
