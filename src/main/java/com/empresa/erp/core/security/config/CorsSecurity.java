package com.empresa.erp.core.security.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CorsSecurity implements WebMvcConfigurer {

    private final String[] allowedOrigins;

    public CorsSecurity(@Value("${app.cors.allowed-origins}") String[] allowedOrigins) {
        this.allowedOrigins = java.util.Arrays.stream(allowedOrigins).map(String::strip).toArray(String[]::new);
        if (this.allowedOrigins.length == 0 || java.util.Arrays.stream(this.allowedOrigins)
                .anyMatch(origem -> !origemValida(origem))) {
            throw new IllegalArgumentException("Origens CORS devem ser HTTP(S) explícitas e canônicas.");
        }
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
            .allowedOrigins(allowedOrigins)
            .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
            .allowedHeaders("*")
            .allowCredentials(false);
    }

    private static boolean origemValida(String valor) {
        try {
            var uri = java.net.URI.create(valor);
            return ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))
                    && uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawQuery() == null
                    && uri.getRawFragment() == null && uri.getRawPath().isEmpty() && !valor.contains("*");
        } catch (IllegalArgumentException invalida) {
            return false;
        }
    }
}