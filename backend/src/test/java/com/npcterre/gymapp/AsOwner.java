package com.npcterre.gymapp;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import jakarta.servlet.http.Cookie;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;

import com.npcterre.gymapp.auth.AuthTokens;

/**
 * Para los tests de la API: todas las peticiones de MockMvc llevan la cookie
 * de sesión de un login válido (el login en sí se prueba en AuthIntegrationTest).
 */
@TestConfiguration(proxyBeanMethods = false)
public class AsOwner {

    @Bean
    MockMvcBuilderCustomizer loggedInAsOwner(AuthTokens tokens) {
        return builder -> builder.defaultRequest(
                get("/").cookie(new Cookie(AuthTokens.COOKIE, tokens.issueForOwner().token())));
    }
}
