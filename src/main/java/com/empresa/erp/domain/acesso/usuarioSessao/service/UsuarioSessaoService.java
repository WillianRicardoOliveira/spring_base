package com.empresa.erp.domain.acesso.usuarioSessao.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;

import java.util.Optional;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import com.empresa.erp.core.exception.RefreshTokenException;
import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.record.TokenJwtSecurity;
import com.empresa.erp.domain.acesso.usuarioSessao.model.UsuarioSessaoModel;
import com.empresa.erp.domain.acesso.usuarioSessao.repository.UsuarioSessaoRepository;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.domain.plataforma.acesso.usuarioSessao.repository.UsuarioSessaoPlataformaRepository;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

@Service
public class UsuarioSessaoService {

    private static final int TAMANHO_REFRESH_TOKEN_BYTES = 64;
    private static final long TEMPO_MINIMO_REFRESH_TOKEN_DIAS = 1;
    private static final Long ID_USUARIO_SISTEMA = 0L;
    private static final String MOTIVO_REFRESH_TOKEN_EXPIRADO = "REFRESH_TOKEN_EXPIRADO";

    private final UsuarioSessaoRepository repository;
    private final TokenSecurity tokenSecurity;
    private final UsuarioSessaoPlataformaRepository sessoesPlataforma;
    private final ContextoOrigemPersistencia contextoOrigem;
    private final TransactionTemplate escritaPlataforma;
    private final TransactionTemplate escritaTenant;
    private final TransactionTemplate leituraPlataforma;
    private final TransactionTemplate leituraTenant;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManagerTenant;

    public UsuarioSessaoService(
            UsuarioSessaoRepository repository,
            TokenSecurity tokenSecurity,
            UsuarioSessaoPlataformaRepository sessoesPlataforma,
            ContextoOrigemPersistencia contextoOrigem,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager plataforma,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager tenant
    ) {
        this.repository = repository;
        this.tokenSecurity = tokenSecurity;
        this.sessoesPlataforma = sessoesPlataforma;
        this.contextoOrigem = contextoOrigem;
        escritaPlataforma = new TransactionTemplate(plataforma);
        escritaTenant = new TransactionTemplate(tenant);
        leituraPlataforma = new TransactionTemplate(plataforma);
        leituraTenant = new TransactionTemplate(tenant);
        leituraPlataforma.setReadOnly(true);
        leituraTenant.setReadOnly(true);
    }

    private <T> T emTransacao(boolean leitura, Function<Origem, T> operacao) {
        Origem origem = contextoOrigem.getOrigem();
        TransactionTemplate transacao = switch (origem) {
            case PLATAFORMA -> leitura ? leituraPlataforma : escritaPlataforma;
            case TENANT -> leitura ? leituraTenant : escritaTenant;
        };
        return transacao.execute(status -> operacao.apply(origem));
    }

    private Optional<UsuarioSessaoModel> buscarSessaoParaAtualizacao(
            Origem origem,
            String refreshTokenHash
    ) {
        return switch (origem) {
            case PLATAFORMA -> sessoesPlataforma.findByRefreshTokenHashAndStatus(
                    refreshTokenHash, StatusEnum.ATIVO
            );
            case TENANT -> Optional.ofNullable(entityManagerTenant.createQuery("""
                    select sessao from UsuarioSessaoModel sessao
                    where sessao.refreshTokenHash = :hash and sessao.status = :status
                    """, UsuarioSessaoModel.class)
                    .setParameter("hash", refreshTokenHash)
                    .setParameter("status", StatusEnum.ATIVO)
                    .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                    .getSingleResultOrNull());
        };
    }

    @Value("${api.security.refresh-token.expiration-days}")
    private Long refreshTokenExpirationDays;

    @PostConstruct
    void validarConfiguracao() {
        if (refreshTokenExpirationDays == null || refreshTokenExpirationDays < TEMPO_MINIMO_REFRESH_TOKEN_DIAS) {
            throw new IllegalStateException(
                    "api.security.refresh-token.expiration-days deve ser configurado com no minimo 1 dia"
            );
        }
    }

    public String criarSessao(
            UsuarioModel usuario,
            String accessTokenJti,
            String ip,
            String userAgent
    ) {
        String refreshToken = gerarRefreshToken();
        String refreshTokenHash = gerarHash(refreshToken);

        var sessao = new UsuarioSessaoModel(
                usuario,
                refreshTokenHash,
                accessTokenJti,
                LocalDateTime.now().plusDays(refreshTokenExpirationDays),
                ip,
                userAgent
        );

        return emTransacao(false, origem -> {
            switch (origem) {
                case PLATAFORMA -> sessoesPlataforma.save(sessao);
                case TENANT -> repository.save(sessao);
            }
            return refreshToken;
        });
    }

    public TokenJwtSecurity renovarSessao(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new ValidacaoException("Refresh token obrigatorio.");
        }

        return emTransacao(false, origem -> {
            String refreshTokenHash = gerarHash(refreshToken);
            UsuarioSessaoModel sessao = buscarSessaoParaAtualizacao(origem, refreshTokenHash)
                    .orElseThrow(() -> new RefreshTokenException("Refresh token invalido."));
            if (!sessao.estaAtiva()) {
                throw new RefreshTokenException("Refresh token expirado ou revogado.");
            }
            var tokenGerado = tokenSecurity.gerarTokenComJti(sessao.getUsuario());
            String novoRefreshToken = gerarRefreshToken();
            String novoRefreshTokenHash = gerarHash(novoRefreshToken);
            sessao.atualizarRefreshToken(
                    novoRefreshTokenHash,
                    tokenGerado.jti(),
                    LocalDateTime.now().plusDays(refreshTokenExpirationDays)
            );
            return new TokenJwtSecurity(tokenGerado.token(), novoRefreshToken);
        });

    }

    public void revogarSessoesDoUsuario(Long idUsuario, Long idUsuarioResponsavel, String motivo) {
        if (idUsuario == null) {
            throw new ValidacaoException("Usuario obrigatorio.");
        }

        if (idUsuarioResponsavel == null) {
            throw new ValidacaoException("Usuario responsavel obrigatorio.");
        }

        if (!StringUtils.hasText(motivo)) {
            throw new ValidacaoException("Motivo da revogacao obrigatorio.");
        }

        emTransacao(false, origem -> {
            var sessoes = switch (origem) {
                case PLATAFORMA -> sessoesPlataforma.findAllByUsuario_IdAndStatus(idUsuario, StatusEnum.ATIVO);
                case TENANT -> repository.findAllByUsuarioIdAndStatus(idUsuario, StatusEnum.ATIVO);
            };
            sessoes.forEach(sessao -> sessao.revogar(idUsuarioResponsavel, motivo));
            return null;
        });

    }

    public void revogarSessoesExpiradas() {
        emTransacao(false, origem -> {
            var limite = LocalDateTime.now();
            var sessoes = switch (origem) {
                case PLATAFORMA -> sessoesPlataforma.findAllByExpiraEmBeforeAndStatus(limite, StatusEnum.ATIVO);
                case TENANT -> repository.findAllByExpiraEmBeforeAndStatus(limite, StatusEnum.ATIVO);
            };
            sessoes.forEach(sessao -> sessao.revogar(ID_USUARIO_SISTEMA, MOTIVO_REFRESH_TOKEN_EXPIRADO));
            return null;
        });

    }

    public void revogarSessao(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new ValidacaoException("Refresh token obrigatorio.");
        }

        emTransacao(false, origem -> {
            String refreshTokenHash = gerarHash(refreshToken);
            UsuarioSessaoModel sessao = buscarSessaoParaAtualizacao(origem, refreshTokenHash)
                    .orElseThrow(() -> new RefreshTokenException("Refresh token invalido."));
            sessao.revogar(sessao.getUsuario().getId(), "LOGOUT");
            return null;
        });

    }
    
    public boolean accessTokenEstaAtivo(String accessTokenJti) {
        if (!StringUtils.hasText(accessTokenJti)) {
            return false;
        }

        return emTransacao(true, origem -> switch (origem) {
            case PLATAFORMA -> sessoesPlataforma.existsByAccessTokenJtiAndStatus(accessTokenJti, StatusEnum.ATIVO);
            case TENANT -> repository.existsByAccessTokenJtiAndStatus(accessTokenJti, StatusEnum.ATIVO);
        });
    }

    public String gerarHash(String refreshToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(refreshToken.getBytes(StandardCharsets.UTF_8));

            return Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(hash);
        } catch (Exception exception) {
            throw new RuntimeException("Erro ao gerar hash do refresh token", exception);
        }
    }

    private String gerarRefreshToken() {
        byte[] bytes = new byte[TAMANHO_REFRESH_TOKEN_BYTES];
        new SecureRandom().nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }
}