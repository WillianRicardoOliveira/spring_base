package com.empresa.erp.core.security.jwt;

import com.empresa.erp.core.contrato.IdentificadorJson;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTCreationException;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.empresa.erp.core.exception.AccessTokenException;
import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import org.springframework.beans.factory.support.ScopeNotActiveException;
import com.empresa.erp.core.security.record.AccessTokenValidadoSecurity;
import com.empresa.erp.core.security.record.TokenGeradoSecurity;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

import jakarta.annotation.PostConstruct;

@Service
public class TokenSecurity {

    private static final String TIPO_ACCESS_TOKEN = "erp-access+jwt";

    private final ContextoOrigemPersistencia contextoOrigem;
    private final ContextoTenant contextoTenant;

    public TokenSecurity(ContextoOrigemPersistencia contextoOrigem, ContextoTenant contextoTenant) {
        this.contextoOrigem = contextoOrigem;
        this.contextoTenant = contextoTenant;
    }

    @Value("${api.security.token.audience}")
    private String audience;

    private static final int TAMANHO_MINIMO_SECRET = 32;
    private static final long TEMPO_MINIMO_EXPIRACAO_MINUTOS = 5;

    @Value("${api.security.token.secret}")
    private String secret;

    @Value("${api.security.token.issuer}")
    private String issuer;

    @Value("${api.security.token.expiration-minutes}")
    private Long expirationMinutes;

    @PostConstruct
    void validarConfiguracao() {
        validarSecret();
        validarIssuer();
        if (!StringUtils.hasText(audience)) {
            throw new IllegalStateException("api.security.token.audience deve ser configurado");
        }
        validarExpiracao();
    }

    private void validarSecret() {
        if (!StringUtils.hasText(secret) || secret.length() < TAMANHO_MINIMO_SECRET) {
            throw new IllegalStateException(
                    "JWT_SECRET/api.security.token.secret deve ser configurado com no minimo 32 caracteres"
            );
        }
    }

    private void validarIssuer() {
        if (!StringUtils.hasText(issuer)) {
            throw new IllegalStateException(
                    "JWT_ISSUER/api.security.token.issuer deve ser configurado"
            );
        }

        if (issuer.contains("\"") || issuer.contains("'")) {
            throw new IllegalStateException(
                    "JWT_ISSUER/api.security.token.issuer nao deve conter aspas"
            );
        }
    }

    private void validarExpiracao() {
        if (expirationMinutes == null || expirationMinutes < TEMPO_MINIMO_EXPIRACAO_MINUTOS) {
            throw new IllegalStateException(
                    "JWT_EXPIRATION_MINUTES/api.security.token.expiration-minutes deve ser configurado com no minimo 5 minutos"
            );
        }
    }

    public String gerarToken(UsuarioModel usuario) {
        return gerarTokenComJti(usuario).token();
    }

    public TokenGeradoSecurity gerarTokenComJti(UsuarioModel usuario) {
        Origem origem = contextoOrigem.getOrigem();
        Long tenantId = origem == Origem.TENANT ? contextoTenant.getIdTenant() : null;
        String jti = UUID.randomUUID().toString();
        new AccessTokenValidadoSecurity(usuario.getEmail(), jti, usuario.getId(), origem, tenantId);

        try {
            var jwt = JWT.create()
                    .withHeader(Map.of("typ", TIPO_ACCESS_TOKEN))
                    .withIssuer(issuer)
                    .withAudience(audience)
                    .withSubject(usuario.getEmail())
                    .withClaim("origem", origem.name())
                    .withJWTId(jti)
                    .withExpiresAt(dataExpiracao());

            boolean textual = IdentificadorJson.Formato.textual()
                    || usuario.getId() > IdentificadorJson.MAXIMO_EXATO
                    || (tenantId != null && tenantId > IdentificadorJson.MAXIMO_EXATO);
            if (textual) {
                jwt.withClaim("versaoIds", "2").withClaim("id", usuario.getId().toString());
                if (tenantId != null) {
                    jwt.withClaim("tenantId", tenantId.toString());
                }
            } else {
                jwt.withClaim("id", usuario.getId());
                if (tenantId != null) {
                    jwt.withClaim("tenantId", tenantId);
                }
            }

            return new TokenGeradoSecurity(jwt.sign(Algorithm.HMAC256(secret)), jti);
        } catch (JWTCreationException exception) {
            throw new IllegalStateException("Falha ao gerar access token.");
        }
    }

    public AccessTokenValidadoSecurity validarAccessToken(String tokenJWT) {
        if (!StringUtils.hasText(tokenJWT)) {
            throw tokenInvalido();
        }

        try {
            var jwt = JWT.require(Algorithm.HMAC256(secret))
                    .withIssuer(issuer)
                    .withAudience(audience)
                    .withClaimPresence("exp")
                    .build()
                    .verify(tokenJWT);

            if (!TIPO_ACCESS_TOKEN.equals(jwt.getType()) || jwt.getExpiresAtAsInstant() == null) {
                throw tokenInvalido();
            }

            var claimOrigem = jwt.getClaim("origem").as(Object.class);
            if (!(claimOrigem instanceof String nomeOrigem)) {
                throw tokenInvalido();
            }

            Origem origem = Origem.valueOf(nomeOrigem);
            var versao = jwt.getClaim("versaoIds");
            boolean textual = !versao.isMissing();
            if (textual && !"2".equals(versao.as(Object.class))) {
                throw tokenInvalido();
            }
            var claimTenant = jwt.getClaim("tenantId");
            Long tenantId = null;
            if (origem == Origem.TENANT) {
                tenantId = lerId(claimTenant.as(Object.class), textual);
            } else if (!claimTenant.isMissing()) {
                throw tokenInvalido();
            }

            var token = new AccessTokenValidadoSecurity(
                    jwt.getSubject(),
                    jwt.getId(),
                    lerId(jwt.getClaim("id").as(Object.class), textual),
                    origem,
                    tenantId
            );

            Origem origemAtual = contextoOrigem.getOrigem();
            if (origemAtual != token.origem()
                    || (origemAtual == Origem.TENANT && !token.tenantId().equals(contextoTenant.getIdTenant()))) {
                throw tokenInvalido();
            }

            return token;
        } catch (JWTVerificationException | IllegalArgumentException
                | ScopeNotActiveException | ValidacaoException exception) {
            throw tokenInvalido();
        }
    }

    public String getSubject(String tokenJWT) {
        return validarAccessToken(tokenJWT).subject();
    }

    public String getJti(String tokenJWT) {
        return validarAccessToken(tokenJWT).jti();
    }

    private static Long lerId(Object valor, boolean textual) {
        if (textual) {
            if (valor instanceof String id) {
                return IdentificadorJson.Formato.ler(id);
            }
            throw tokenInvalido();
        }
        if (valor instanceof Long id) {
            return id;
        }
        if (valor instanceof Integer id) {
            return id.longValue();
        }
        throw tokenInvalido();
    }

    private static AccessTokenException tokenInvalido() {
        return new AccessTokenException("Token JWT invalido ou expirado.");
    }

    private Instant dataExpiracao() {
        return Instant.now().plus(expirationMinutes, ChronoUnit.MINUTES);
    }
}