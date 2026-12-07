package com.npcterre.gymapp.config;

import java.time.Duration;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * La PWA compilada se sirve desde el propio backend (mismo dominio: sin CORS y
 * con la cookie de sesión SameSite=Strict). Los ficheros de /assets llevan un
 * hash en el nombre, así que se pueden cachear un año; index.html y sw.js no,
 * para que las versiones nuevas lleguen.
 */
@Configuration
class StaticResourcesConfig implements WebMvcConfigurer {

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**")
            .addResourceLocations("classpath:/static/assets/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
        registry.addResourceHandler("/sw.js", "/index.html", "/manifest.webmanifest")
            .addResourceLocations("classpath:/static/")
            .setCacheControl(CacheControl.noCache());
    }
}
