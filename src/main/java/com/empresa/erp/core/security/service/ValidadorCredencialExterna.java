package com.empresa.erp.core.security.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.beans.factory.support.ScopeNotActiveException;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.empresa.erp.core.exception.SsoAuthenticationException;
import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;

/**
 * Valida access tokens delegados do Microsoft Entra ID v2 na nuvem pública.
 * Cada contexto usa configuração confiável própria. Esta classe não é
 * registrada automaticamente no Spring.
 */
public final class ValidadorCredencialExterna {

    private static final String AUTORIDADE_ENTRA = "https://login.microsoftonline.com/";
    private static final UUID UUID_ZERO = new UUID(0, 0);
    private static final Pattern ESCOPO_OAUTH = Pattern.compile("[\\x21\\x23-\\x5B\\x5D-\\x7E]+");

    private final ContextoOrigemPersistencia contextoOrigem;
    private final ContextoTenant contextoTenant;
    private final PoliticaValidacao plataforma;
    private final Map<Long, PoliticaValidacao> tenants;

    public ValidadorCredencialExterna(
            ContextoOrigemPersistencia contextoOrigem,
            ContextoTenant contextoTenant,
            PoliticaEntra plataforma,
            Map<Long, PoliticaEntra> tenants
    ) {
        if (contextoOrigem == null || contextoTenant == null || tenants == null) {
            throw configuracaoInvalida();
        }
        this.contextoOrigem = contextoOrigem;
        this.contextoTenant = contextoTenant;

        Set<UUID> audiencias = new HashSet<>();
        if (plataforma == null) {
            this.plataforma = null;
        } else {
            audiencias.add(plataforma.audiencia());
            this.plataforma = PoliticaValidacao.criar(plataforma);
        }

        Map<Long, PoliticaValidacao> politicas = new HashMap<>();
        tenants.forEach((tenantId, politica) -> {
            if (tenantId == null || tenantId <= 0L || politica == null
                    || !audiencias.add(politica.audiencia())) {
                throw configuracaoInvalida();
            }
            politicas.put(tenantId, PoliticaValidacao.criar(politica));
        });
        this.tenants = Map.copyOf(politicas);
    }

    public IdentidadeExternaVerificada validar(String credencial) {
        if (credencial == null || credencial.isBlank()) {
            throw credencialInvalida();
        }
        try {
            PoliticaValidacao politica = switch (contextoOrigem.getOrigem()) {
                case PLATAFORMA -> plataforma;
                case TENANT -> tenants.get(contextoTenant.getIdTenant());
            };
            if (politica == null) {
                throw credencialInvalida();
            }
            Jwt jwt = politica.decoder().decode(credencial);
            politica.validarClaims(jwt);
            return new IdentidadeExternaVerificada(
                    politica.issuer(), texto(jwt, "sub")
            );
        } catch (JwtException | ValidacaoException | ScopeNotActiveException exception) {
            throw credencialInvalida();
        }
    }

    private static String texto(Jwt jwt, String claim) {
        return jwt.getClaims().get(claim) instanceof String valor ? valor : null;
    }

    private static SsoAuthenticationException credencialInvalida() {
        return new SsoAuthenticationException("Credencial externa invalida ou nao autorizada.");
    }

    private static IllegalArgumentException configuracaoInvalida() {
        return new IllegalArgumentException("Politica de credencial externa invalida.");
    }

    /**
     * Define o diretório Entra, o ID da API, os clientes autorizados
     * e o escopo delegado específico de login.
     */
    public record PoliticaEntra(UUID diretorio, UUID audiencia, Set<UUID> clientes, String escopo) {

        public PoliticaEntra {
            if (diretorio == null || UUID_ZERO.equals(diretorio)
                    || audiencia == null || UUID_ZERO.equals(audiencia)
                    || clientes == null || clientes.isEmpty()
                    || clientes.stream().anyMatch(Objects::isNull)
                    || clientes.contains(UUID_ZERO) || clientes.contains(audiencia)
                    || escopo == null || !ESCOPO_OAUTH.matcher(escopo).matches()) {
                throw configuracaoInvalida();
            }
            clientes = Set.copyOf(clientes);
        }

        @Override
        public String toString() {
            return "PoliticaEntra[configuracao=REDACTED]";
        }
    }

    private record PoliticaValidacao(PoliticaEntra configuracao, String issuer, JwtDecoder decoder) {

        static PoliticaValidacao criar(PoliticaEntra configuracao) {
            String autoridade = AUTORIDADE_ENTRA + configuracao.diretorio();
            String issuer = autoridade + "/v2.0";
            NimbusJwtDecoder decoder = NimbusJwtDecoder
                    .withJwkSetUri(autoridade + "/discovery/v2.0/keys")
                    .jwsAlgorithm(SignatureAlgorithm.RS256)
                    .build();
            decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
            return new PoliticaValidacao(configuracao, issuer, decoder);
        }

        void validarClaims(Jwt jwt) {
            String cliente = texto(jwt, "azp");
            String escopos = texto(jwt, "scp");
            String tipoIdentidade = texto(jwt, "idtyp");

            if (!"JWT".equals(jwt.getHeaders().get("typ"))
                    || !"2.0".equals(texto(jwt, "ver"))
                    || !configuracao.diretorio().toString().equals(texto(jwt, "tid"))
                    || !List.of(configuracao.audiencia().toString()).equals(jwt.getAudience())
                    || jwt.getExpiresAt() == null || jwt.getNotBefore() == null
                    || (jwt.hasClaim("idtyp") && !"user".equals(tipoIdentidade))
                    || cliente == null
                    || configuracao.clientes().stream().noneMatch(id -> id.toString().equals(cliente))
                    || escopos == null
                    || !List.of(escopos.split(" ")).contains(configuracao.escopo())) {
                throw credencialInvalida();
            }
        }
    }
}
