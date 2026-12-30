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
        String[] web = java.util.Arrays.stream(allowedOrigins)
                .filter(o -> o.startsWith("https://")).toArray(String[]::new);
        for (String rota : new String[]{"/login/web", "/login/web/refresh", "/login/web/logout", "/login/web/sso"}) {
            if (web.length == 0) break;
            registry.addMapping(rota)
                    .allowedOrigins(web)
                    .allowedMethods("POST", "OPTIONS")
                    .allowedHeaders("Content-Type", "X-ERP-Contrato", "X-ERP-Web")
                    .allowCredentials(true);
        }
        registry.addMapping("/**")
            .allowedOrigins(allowedOrigins)
            .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
            .allowedHeaders("*")
            .allowCredentials(false);
    }

    public boolean permiteWeb(String origem, String host) {
        return origem != null && origem.startsWith("https://")
                && java.util.Arrays.asList(allowedOrigins).contains(origem)
                && java.net.URI.create(origem).getHost().equalsIgnoreCase(host);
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