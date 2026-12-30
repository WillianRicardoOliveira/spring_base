package com.empresa.erp.core.security.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.CorsFilter;

import com.empresa.erp.core.tenant.config.ResolucaoTenantProperties;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.filter.ResolucaoTenantFilter;
import com.empresa.erp.core.tenant.service.ResolucaoTenantService;
import com.empresa.erp.core.organizacao.filter.ContextoOrganizacaoFilter;
import com.empresa.erp.core.organizacao.service.ContextoOrganizacaoService;
import com.empresa.erp.core.security.filter.AutoridadesPlataformaFilter;
import com.empresa.erp.core.security.filter.FilterSecurity;
import com.empresa.erp.core.security.handler.AcessoNegadoHandler;
import com.empresa.erp.core.security.handler.AutenticacaoEntryPoint;
import com.empresa.erp.core.security.service.AutoridadesOrganizacaoService;
import com.empresa.erp.core.security.service.AutoridadesPlataformaService;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableConfigurationProperties(ResolucaoTenantProperties.class)
@EnableWebSecurity
@EnableMethodSecurity(
        prePostEnabled = true,
        securedEnabled = true
)
@RequiredArgsConstructor
public class ConfigSecurity {

    private final FilterSecurity filter;

    private final AutenticacaoEntryPoint
            autenticacaoEntryPoint;

    private final AcessoNegadoHandler
            acessoNegadoHandler;

    @Value("${app.security.swagger-public:false}")
    private boolean swaggerPublic;

    Filter exigirHttps() {
        return (request, response, chain) -> {
            if (!request.isSecure()) {
                acessoNegadoHandler.handle((HttpServletRequest) request, (HttpServletResponse) response,
                        new AccessDeniedException("HTTPS obrigatório"));
                return;
            }
            chain.doFilter(request, response);
        };
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            ContextoOrganizacaoService
                    contextoOrganizacaoService,
            AutoridadesOrganizacaoService
                    autoridadesOrganizacaoService,
            AutoridadesPlataformaService
                    autoridadesPlataformaService,
            ContextoOrigemPersistencia contextoOrigem,
            ResolucaoTenantService resolucaoTenantService,
            ResolucaoTenantProperties resolucaoTenantProperties,
            ObjectMapper objectMapper
    ) throws Exception {
        var autoridadesPlataformaFilter =
                new AutoridadesPlataformaFilter(
                        autoridadesPlataformaService,
                        contextoOrigem,
                        acessoNegadoHandler
                );

        var contextoOrganizacaoFilter =
                new ContextoOrganizacaoFilter(
                        contextoOrganizacaoService,
                        autoridadesOrganizacaoService,
                        acessoNegadoHandler,
                        objectMapper
                );

        RequestMatcher rotasPlataforma = new OrRequestMatcher(
                PathPatternRequestMatcher.pathPattern("/plataforma"),
                PathPatternRequestMatcher.pathPattern("/plataforma/**")
        );
        RequestMatcher rotasPermitidasNaPlataforma =
                new OrRequestMatcher(
                        rotasPlataforma,
                        PathPatternRequestMatcher.pathPattern("/login"),
                        PathPatternRequestMatcher.pathPattern("/login/**"),
                        PathPatternRequestMatcher.pathPattern("/v3/api-docs"),
                        PathPatternRequestMatcher.pathPattern("/v3/api-docs/**"),
                        PathPatternRequestMatcher.pathPattern("/swagger-ui.html"),
                        PathPatternRequestMatcher.pathPattern("/swagger-ui/**")
                );
        var resolucaoTenantFilter = new ResolucaoTenantFilter(
                contextoOrigem,
                resolucaoTenantService,
                resolucaoTenantProperties.baseDomain(),
                resolucaoTenantProperties.platformHosts(),
                rotasPlataforma,
                rotasPermitidasNaPlataforma,
                objectMapper
        );

        var credenciaisEmJson = new OrRequestMatcher(
                PathPatternRequestMatcher.pathPattern(HttpMethod.POST, "/login"),
                PathPatternRequestMatcher.pathPattern(HttpMethod.POST, "/login/refresh"),
                PathPatternRequestMatcher.pathPattern(HttpMethod.POST, "/login/logout"),
                PathPatternRequestMatcher.pathPattern(HttpMethod.POST, "/plataforma/organizacao/convite/consulta"),
                PathPatternRequestMatcher.pathPattern(HttpMethod.POST, "/plataforma/organizacao/convite/aceite/novo-usuario")
        );

        return http
                .csrf(csrf -> csrf.requireCsrfProtectionMatcher(request -> {
                    if (!CsrfFilter.DEFAULT_CSRF_MATCHER.matches(request)) {
                        return false;
                    }
                    // SessaoWeb exige origem HTTPS autorizada e cabeçalho não simples antes de ler cookies.
                    // As rotas JSON legadas não usam cookies.
                    return credenciaisEmJson.matches(request) && !conteudoJson(request.getContentType());
                }))
                .cors(Customizer.withDefaults())
                .sessionManagement(sm ->
                        sm.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )
                .exceptionHandling(ex ->
                        ex.authenticationEntryPoint(
                                autenticacaoEntryPoint
                        ).accessDeniedHandler(
                                acessoNegadoHandler
                        )
                )
                .authorizeHttpRequests(req -> {
                    req.requestMatchers(
                            HttpMethod.POST,
                            "/login/sso", "/login/web/sso"
                    ).denyAll();

                    req.requestMatchers(
                            HttpMethod.POST,
                            "/login", "/login/web", "/login/web/refresh", "/login/web/logout"
                    ).permitAll();

                    req.requestMatchers(
                            HttpMethod.POST,
                            "/login/refresh"
                    ).permitAll();

                    req.requestMatchers(
                            HttpMethod.POST,
                            "/login/logout"
                    ).permitAll();

                    req.requestMatchers(
                            HttpMethod.POST,
                            "/plataforma/organizacao/"
                                    + "convite/consulta"
                    ).permitAll();

                    req.requestMatchers(
                            HttpMethod.POST,
                            "/plataforma/organizacao/"
                                    + "convite/aceite/novo-usuario"
                    ).permitAll();

                    if (swaggerPublic) {
                        req.requestMatchers(
                                "/v3/api-docs/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**"
                        ).permitAll();
                    }

                    req.anyRequest().authenticated();
                })
                .addFilterBefore(
                        resolucaoTenantFilter,
                        CorsFilter.class
                )
                .addFilterBefore(exigirHttps(), ResolucaoTenantFilter.class)
                .addFilterBefore(
                        filter,
                        UsernamePasswordAuthenticationFilter.class
                )
                .addFilterAfter(
                        autoridadesPlataformaFilter,
                        FilterSecurity.class
                )
                .addFilterAfter(
                        contextoOrganizacaoFilter,
                        AutoridadesPlataformaFilter.class
                )
                .build();
    }

    @Bean
    AuthenticationManager authenticationManager(
            AuthenticationConfiguration configuration
    ) throws Exception {
        return configuration
                .getAuthenticationManager();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
    private static boolean conteudoJson(String tipo) {
        if (tipo == null) {
            return false;
        }
        try {
            return MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(tipo));
        } catch (IllegalArgumentException invalido) {
            return false;
        }
    }
}