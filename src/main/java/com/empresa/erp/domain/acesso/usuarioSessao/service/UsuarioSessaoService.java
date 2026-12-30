package com.empresa.erp.domain.acesso.usuarioSessao.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;

import java.util.Optional;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import com.empresa.erp.core.exception.RefreshTokenException;
import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.record.TokenJwtSecurity;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;
import com.empresa.erp.domain.acesso.usuarioSessao.model.UsuarioSessaoModel;
import com.empresa.erp.domain.acesso.usuarioSessao.repository.UsuarioSessaoRepository;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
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

    @Autowired
    private ContextoTenant contextoTenant;

    @Autowired(required = false)
    private ProdutorLogoutTenant produtorLogout;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager entityManagerPlataforma;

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

    public GeracaoSessao capturarGeracaoDeAutenticacao() {
        if (contextoOrigem.getOrigem() == Origem.PLATAFORMA) {
            return null;
        }
        long tenant = contextoTenant.getIdTenant();
        Long geracao = leituraTenant.execute(status -> consultarGeracao(tenant, false));
        if (geracao == null || geracao <= 0) {
            throw new ValidacaoException("Emissao de sessao empresarial indisponivel.");
        }
        return new GeracaoSessao(tenant, geracao);
    }

    public void protegerGeracaoDeEmissao(GeracaoSessao esperada) {
        if (contextoOrigem.getOrigem() == Origem.PLATAFORMA) {
            if (esperada != null) {
                throw new ValidacaoException("Origem da sessao incompativel.");
            }
            return;
        }
        long tenant = contextoTenant.getIdTenant();
        if (esperada == null || esperada.tenant != tenant || !entityManagerTenant.isJoinedToTransaction()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new ValidacaoException("Emissao de sessao empresarial indisponivel.");
        }
        Long atual = consultarGeracao(tenant, true);
        if (atual == null || atual != esperada.geracao) {
            throw new ValidacaoException("Emissao de sessao empresarial indisponivel.");
        }
    }

    private Long consultarGeracao(long tenant, boolean bloquear) {
        Object valor = entityManagerTenant.createNativeQuery("""
                SELECT geracao FROM tenant_seguranca_sessao
                WHERE id = 1 AND tenant_id = :tenant AND emissao_bloqueada = FALSE
                """ + (bloquear ? " FOR SHARE" : "")).setParameter("tenant", tenant).getSingleResultOrNull();
        return valor instanceof Number numero ? numero.longValue() : null;
    }

    private void vincularGeracao(UsuarioSessaoModel sessao, GeracaoSessao geracao) {
        entityManagerTenant.flush();
        if (entityManagerTenant.createNativeQuery("""
                UPDATE usuario_sessao SET geracao_seguranca = :geracao
                WHERE id = :id AND geracao_seguranca IS NULL
                """).setParameter("geracao", geracao.geracao).setParameter("id", sessao.getId())
                .executeUpdate() != 1) {
            throw new IllegalStateException("A geracao da sessao nao foi vinculada.");
        }
    }

    private void exigirSessaoDaGeracao(UsuarioSessaoModel sessao, GeracaoSessao geracao) {
        if (geracao != null && entityManagerTenant.createNativeQuery("""
                SELECT id FROM usuario_sessao WHERE id = :id AND geracao_seguranca = :geracao
                """).setParameter("id", sessao.getId()).setParameter("geracao", geracao.geracao)
                .getSingleResultOrNull() == null) {
            throw refreshInvalido();
        }
    }

    public static final class GeracaoSessao {
        private final long tenant;
        private final long geracao;

        private GeracaoSessao(long tenant, long geracao) {
            this.tenant = tenant;
            this.geracao = geracao;
        }

        public long numero() { return geracao; }
    }

    public String criarSessao(
            UsuarioModel usuario,
            String accessTokenJti,
            String ip,
            String userAgent
    ) {
        return criarSessao(usuario, accessTokenJti, ip, userAgent, null);
    }

    public String criarSessao(UsuarioModel usuario, String accessTokenJti, String ip, String userAgent,
            GeracaoSessao geracao) {
        return criarSessao(usuario, accessTokenJti, ip, userAgent, geracao, null);
    }

    public String criarSessao(UsuarioModel usuario, String accessTokenJti, String ip, String userAgent,
            GeracaoSessao geracao, byte[] revogacao) {
        exigirTransacaoPropria();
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

        if (revogacao != null) sessao.vincularRevogacao(revogacao);
        return emTransacao(false, origem -> {
            try {
                protegerGeracaoDeEmissao(geracao);
            } catch (ValidacaoException recusada) {
                throw new org.springframework.security.authentication.BadCredentialsException("Credenciais invalidas");
            }
            switch (origem) {
                case PLATAFORMA -> {
                    protegerCredencialPlataforma(usuario);
                    sessoesPlataforma.save(sessao);
                }
                case TENANT -> {
                    protegerCredencialAutenticada(usuario);
                    repository.save(sessao);
                    vincularGeracao(sessao, geracao);
                }
            }
            return refreshToken;
        });
    }

    private void protegerCredencialPlataforma(UsuarioModel usuario) {
        Object senha = entityManagerPlataforma.createNativeQuery("""
                SELECT senha FROM usuario WHERE id = :id AND status = :ativo FOR SHARE
                """).setParameter("id", usuario.getId()).setParameter("ativo", StatusEnum.ATIVO.ordinal())
                .getSingleResultOrNull();
        if (!mesmaCredencial(usuario.getSenha(), senha)) {
            throw new org.springframework.security.authentication.BadCredentialsException("Credenciais invalidas");
        }
    }

    private static boolean mesmaCredencial(String autenticada, Object vigente) {
        return autenticada != null && vigente instanceof String senha
                && MessageDigest.isEqual(autenticada.getBytes(StandardCharsets.UTF_8),
                        senha.getBytes(StandardCharsets.UTF_8));
    }

    /** A credencial carregada pelo provedor de senha deve continuar vigente até o commit. */
    private void protegerCredencialAutenticada(UsuarioModel usuario) {
        Object[] vigente = (Object[]) entityManagerTenant.createNativeQuery("""
                SELECT senha, revisao_credencial FROM usuario WHERE id = :id AND status = :ativo FOR SHARE
                """).setParameter("id", usuario.getId()).setParameter("ativo", StatusEnum.ATIVO.ordinal())
                .getSingleResultOrNull();
        String autenticada = usuario.getSenha();
        Long revisao = usuario.getRevisaoCredencial();
        if (vigente == null || revisao == null || revisao <= 0 || !(vigente[1] instanceof Number atual)
                || atual.longValue() != revisao || !mesmaCredencial(autenticada, vigente[0])) {
            throw new org.springframework.security.authentication.BadCredentialsException("Credenciais invalidas");
        }
    }

    /**
     * Grava a sessão externa na transação de escrita já aberta na origem.
     * O vínculo e o usuário devem estar gerenciados e bloqueados nessa unidade.
     * O chamador só deve disponibilizar os tokens após o commit.
     */
    public String criarSessaoExterna(
            UsuarioModel usuario,
            UsuarioIdentidadeExternaModel vinculo,
            String accessTokenJti,
            String ip,
            String userAgent
    ) {
        return criarSessaoExterna(usuario, vinculo, accessTokenJti, ip, userAgent, null);
    }

    public String criarSessaoExterna(UsuarioModel usuario, UsuarioIdentidadeExternaModel vinculo,
            String accessTokenJti, String ip, String userAgent, GeracaoSessao geracao) {
        return criarSessaoExterna(usuario, vinculo, accessTokenJti, ip, userAgent, geracao, null);
    }

    public String criarSessaoExterna(UsuarioModel usuario, UsuarioIdentidadeExternaModel vinculo,
            String accessTokenJti, String ip, String userAgent, GeracaoSessao geracao, byte[] revogacao) {
        protegerGeracaoDeEmissao(geracao);
        Origem origem = contextoOrigem.getOrigem();
        EntityManager entityManager = switch (origem) {
            case PLATAFORMA -> entityManagerPlataforma;
            case TENANT -> entityManagerTenant;
        };
        if (!entityManager.isJoinedToTransaction()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalTransactionStateException("A sessao externa exige transacao de escrita na origem.");
        }

        if (vinculo == null || usuario == null || !StringUtils.hasText(accessTokenJti)
                || !entityManager.contains(vinculo) || !entityManager.contains(usuario)
                || entityManager.getLockMode(vinculo) != LockModeType.PESSIMISTIC_WRITE
                || entityManager.getLockMode(usuario) != LockModeType.PESSIMISTIC_WRITE
                || !usuario.isEnabled()) {
            throw new ValidacaoException("Identidade externa incompativel com a sessao.");
        }

        String refreshToken = gerarRefreshToken();
        var sessao = UsuarioSessaoModel.criarComIdentidadeExterna(
                usuario, vinculo, gerarHash(refreshToken), accessTokenJti,
                LocalDateTime.now().plusDays(refreshTokenExpirationDays), ip, userAgent
        );
        if (revogacao != null) sessao.vincularRevogacao(revogacao);
        entityManager.persist(sessao);
        if (origem == Origem.TENANT) {
            vincularGeracao(sessao, geracao);
        }
        return refreshToken;
    }

    public TokenJwtSecurity renovarSessao(String refreshToken) {
        return renovarSessao(refreshToken, null);
    }

    public TokenJwtSecurity renovarSessao(String refreshToken, byte[] revogacao) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new ValidacaoException("Refresh token obrigatorio.");
        }

        exigirTransacaoPropria();
        var geracao = capturarGeracaoDeAutenticacao();
        String hash = gerarHash(refreshToken);
        Origem origem = contextoOrigem.getOrigem();
        TransactionTemplate transacao = switch (origem) {
            case PLATAFORMA -> escritaPlataforma;
            case TENANT -> escritaTenant;
        };
        EntityManager entityManager = switch (origem) {
            case PLATAFORMA -> entityManagerPlataforma;
            case TENANT -> entityManagerTenant;
        };

        return transacao.execute(status -> {
            protegerGeracaoDeEmissao(geracao);
            Object[] ids = entityManager.createQuery("""
                    select sessao.id, sessao.usuario.id, sessao.idVinculoExterno
                    from UsuarioSessaoModel sessao
                    where sessao.refreshTokenHash = :hash and sessao.status = :ativo
                      and sessao.idVinculoExterno is not null
                    """, Object[].class)
                    .setParameter("hash", hash)
                    .setParameter("ativo", StatusEnum.ATIVO)
                    .getSingleResultOrNull();

            if (ids == null) {
                var sessao = buscarSessaoParaAtualizacao(origem, hash)
                        .orElseThrow(UsuarioSessaoService::refreshInvalido);
                if (sessao.getIdVinculoExterno() != null) {
                    throw refreshInvalido();
                }
                exigirSessaoDaGeracao(sessao, geracao);
                return rotacionar(sessao, sessao.getUsuario(), revogacao);
            }

            if (!status.isNewTransaction()) {
                throw new IllegalTransactionStateException("A renovacao externa exige uma transacao propria.");
            }

            Long idSessao = (Long) ids[0];
            Long idUsuario = (Long) ids[1];
            Long idVinculo = (Long) ids[2];

            var vinculo = entityManager.find(UsuarioIdentidadeExternaModel.class, idVinculo);
            if (vinculo == null) {
                throw refreshInvalido();
            }
            entityManager.refresh(vinculo, LockModeType.PESSIMISTIC_WRITE);
            if (!vinculo.estaAtivo() || !idUsuario.equals(vinculo.getIdUsuario())) {
                throw refreshInvalido();
            }

            var usuario = entityManager.find(UsuarioModel.class, idUsuario);
            if (usuario == null) {
                throw refreshInvalido();
            }
            entityManager.refresh(usuario, LockModeType.PESSIMISTIC_WRITE);
            if (!usuario.isEnabled()) {
                throw refreshInvalido();
            }

            var sessao = entityManager.find(UsuarioSessaoModel.class, idSessao);
            if (sessao == null) {
                throw refreshInvalido();
            }
            entityManager.refresh(sessao, LockModeType.PESSIMISTIC_WRITE);
            if (!hash.equals(sessao.getRefreshTokenHash())
                    || !idVinculo.equals(sessao.getIdVinculoExterno())
                    || !idUsuario.equals(sessao.getUsuario().getId())) {
                throw refreshInvalido();
            }
            exigirSessaoDaGeracao(sessao, geracao);
            return rotacionar(sessao, usuario, revogacao);
        });
    }

    private TokenJwtSecurity rotacionar(UsuarioSessaoModel sessao, UsuarioModel usuario, byte[] revogacao) {
        if (!sessao.correspondeAoCanal(revogacao)) throw refreshInvalido();
        if (!sessao.estaAtiva()) {
            throw new RefreshTokenException("Refresh token expirado ou revogado.");
        }
        var acesso = tokenSecurity.gerarTokenComJti(usuario);
        String renovacao = gerarRefreshToken();
        sessao.atualizarRefreshToken(
                gerarHash(renovacao),
                acesso.jti(),
                LocalDateTime.now().plusDays(refreshTokenExpirationDays)
        );
        return new TokenJwtSecurity(acesso.token(), renovacao);
    }

    private static void exigirTransacaoPropria() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalTransactionStateException("A operacao da sessao exige transacao propria.");
        }
    }

    private static RefreshTokenException refreshInvalido() {
        return new RefreshTokenException("Refresh token invalido.");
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

        if (contextoOrigem.getOrigem() == Origem.TENANT) {
            if (produtorLogout == null) {
                throw new IllegalStateException("Produtor do diario de sessoes indisponivel.");
            }
            revogarEmLotesComDiario(idUsuario, idUsuarioResponsavel, motivo);
            return;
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

    private void revogarEmLotesComDiario(long usuario, long ator, String motivo) {
        exigirTransacaoPropria();
        long tenant = contextoTenant.getIdTenant();
        var autenticacao = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (autenticacao == null || !autenticacao.isAuthenticated()
                || !(autenticacao.getPrincipal() instanceof com.empresa.erp.core.security.model.UsuarioAutenticado operador)
                || !operador.isEnabled() || !Long.valueOf(ator).equals(operador.getId())
                || (ator != usuario && autenticacao.getAuthorities().stream()
                        .noneMatch(autoridade -> "ACESSO_USUARIO_EXCLUIR".equals(autoridade.getAuthority())))) {
            throw new org.springframework.security.access.AccessDeniedException("Operador de revogacao invalido.");
        }
        // O maior ID ativo inicial delimita a faixa. As páginas revalidam o conjunto ativo nessa faixa.
        Number ultimo = leituraTenant.execute(status -> (Number) entityManagerTenant.createNativeQuery("""
                SELECT MAX(id) FROM usuario_sessao WHERE id_usuario = :usuario AND status = :ativo
                """).setParameter("usuario", usuario).setParameter("ativo", StatusEnum.ATIVO.ordinal()).getSingleResult());
        if (ultimo == null) {
            return;
        }
        long cursor = 0;
        while (cursor < ultimo.longValue()) {
            long apos = cursor;
            var pagina = leituraTenant.execute(status -> entityManagerTenant.createNativeQuery("""
                    SELECT id, geracao_seguranca FROM usuario_sessao
                    WHERE id_usuario = :usuario AND status = :ativo AND id > :apos AND id <= :ultimo
                    ORDER BY id
                    """).setParameter("usuario", usuario).setParameter("ativo", StatusEnum.ATIVO.ordinal())
                    .setParameter("apos", apos).setParameter("ultimo", ultimo.longValue()).setMaxResults(32).getResultList());
            if (pagina == null || pagina.isEmpty()) {
                return;
            }
            for (Object linha : pagina) {
                var campos = (Object[]) linha;
                long id = ((Number) campos[0]).longValue();
                if (!(campos[1] instanceof Number geracao) || geracao.longValue() <= 0) {
                    throw new IllegalStateException("Geracao da sessao nao confirmada.");
                }
                var evento = produtorLogout.reservar(tenant, usuario, id, geracao.longValue(), ator);
                String recibo = produtorLogout.recibo(evento);
                escritaTenant.executeWithoutResult(status -> {
                    if (contextoTenant.getIdTenant() != tenant
                            || !Long.valueOf(geracao.longValue()).equals(consultarGeracao(tenant, true))) {
                        throw new IllegalStateException("Revogacao de sessao requer reconciliacao.");
                    }
                    Number estado = (Number) entityManagerTenant.createNativeQuery("""
                            SELECT status FROM usuario_sessao
                            WHERE id = :id AND id_usuario = :usuario AND geracao_seguranca = :geracao
                            FOR UPDATE
                            """).setParameter("id", id).setParameter("usuario", usuario)
                            .setParameter("geracao", geracao.longValue()).getSingleResultOrNull();
                    if (estado == null) {
                        throw new IllegalStateException("Revogacao de sessao requer reconciliacao.");
                    }
                    if (estado.intValue() != StatusEnum.ATIVO.ordinal()) {
                        if (!reciboRevogacaoGravado(evento, recibo)) {
                            throw new IllegalStateException("Revogacao de sessao requer reconciliacao.");
                        }
                        return;
                    }
                    var sessao = entityManagerTenant.find(UsuarioSessaoModel.class, id);
                    sessao.revogar(ator, motivo);
                    gravarReciboRevogacao(evento, recibo);
                });
                produtorLogout.confirmar(evento, recibo);
                cursor = id;
            }
        }
    }

    public void revogarSessoesExpiradas() {
        emTransacao(false, origem -> {
            var limite = LocalDateTime.now();
            switch (origem) {
                case PLATAFORMA -> revogarSessoesExpiradasPlataforma(limite);
                case TENANT -> repository.findAllByExpiraEmBeforeAndStatus(limite, StatusEnum.ATIVO)
                        .forEach(sessao -> sessao.revogar(ID_USUARIO_SISTEMA, MOTIVO_REFRESH_TOKEN_EXPIRADO));
            }
            return null;
        });
    }

    /**
     * Executa a manutenção central fora do contexto de requisição.
     */
    public void revogarSessoesExpiradasPlataforma() {
        escritaPlataforma.executeWithoutResult(status ->
                revogarSessoesExpiradasPlataforma(LocalDateTime.now()));
    }

    /**
     * Revoga sessões expiradas de um tenant selecionado pelo catálogo central.
     * A transação encerra antes da remoção do contexto interno.
     */
    public void revogarSessoesExpiradasTenant(Long idTenant) {
        contextoTenant.executarManutencao(idTenant, () ->
                escritaTenant.executeWithoutResult(status -> {
                    var limite = LocalDateTime.now();
                    revogarSessoesAindaExpiradas(
                            entityManagerTenant,
                            repository.findAllByExpiraEmBeforeAndStatus(limite, StatusEnum.ATIVO),
                            limite);
                }));
    }

    private void revogarSessoesExpiradasPlataforma(LocalDateTime limite) {
        revogarSessoesAindaExpiradas(
                entityManagerPlataforma,
                sessoesPlataforma.findAllByExpiraEmBeforeAndStatus(limite, StatusEnum.ATIVO),
                limite);
    }

    private void revogarSessoesAindaExpiradas(
            EntityManager entityManager,
            List<UsuarioSessaoModel> candidatas,
            LocalDateTime limite
    ) {
        candidatas.stream()
                .sorted(Comparator.comparing(UsuarioSessaoModel::getId))
                .forEach(sessao -> {
                    // A consulta inicial seleciona candidatas. A releitura com bloqueio
                    // observa renovações ou revogações concluídas antes da manutenção.
                    entityManager.refresh(sessao, LockModeType.PESSIMISTIC_WRITE);
                    if (sessao.getStatus() == StatusEnum.ATIVO
                            && sessao.getRevogadoEm() == null
                            && sessao.getExpiraEm().isBefore(limite)) {
                        sessao.revogar(ID_USUARIO_SISTEMA, MOTIVO_REFRESH_TOKEN_EXPIRADO);
                    }
                });
    }

    public void revogarSessao(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new ValidacaoException("Refresh token obrigatorio.");
        }

        encerrar(gerarHash(refreshToken), null);
    }

    public void revogarSessaoWeb(byte[] revogacao) {
        if (revogacao == null || revogacao.length != 32) throw refreshInvalido();
        byte[] prova = revogacao.clone();
        try {
            encerrar(null, prova);
        } catch (RefreshTokenException ausente) {
            // A resposta anterior pode ter sido perdida após o commit. Não emitir outro recibo.
            if (produtorLogout != null && contextoOrigem.getOrigem() == Origem.TENANT) {
                reconfirmarLogoutComDiario(prova);
            } else if (!revogacaoConfirmada(prova)) {
                throw ausente;
            }
        }
    }

    private void reconfirmarLogoutComDiario(byte[] prova) {
        long tenant = contextoTenant.getIdTenant();
        var evento = escritaTenant.execute(status -> {
            Long geracao = consultarGeracao(tenant, true);
            Object[] alvo = (Object[]) entityManagerTenant.createNativeQuery("""
                    SELECT id, id_usuario, geracao_seguranca FROM usuario_sessao
                    WHERE revogacao_token_hash = :hash AND status = :inativo AND revogado_em IS NOT NULL
                      AND revogado_por = id_usuario AND motivo_revogacao = 'LOGOUT' FOR SHARE
                    """).setParameter("hash", prova).setParameter("inativo", StatusEnum.INATIVO.ordinal())
                    .getSingleResultOrNull();
            if (alvo == null) throw refreshInvalido();
            if (contextoTenant.getIdTenant() != tenant || !(alvo[2] instanceof Number revisao)
                    || !Long.valueOf(revisao.longValue()).equals(geracao)) {
                throw new IllegalStateException("Logout aguarda reconciliacao do recibo.");
            }
            long usuario = ((Number) alvo[1]).longValue();
            var anterior = ProdutorLogoutTenant.eventoLogout(
                    tenant, usuario, ((Number) alvo[0]).longValue(), geracao, usuario);
            if (!reciboRevogacaoGravado(anterior, produtorLogout.recibo(anterior))) {
                throw new IllegalStateException("Logout aguarda reconciliacao do recibo.");
            }
            return anterior;
        });
        produtorLogout.confirmar(evento, produtorLogout.recibo(evento));
    }

    private boolean revogacaoConfirmada(byte[] prova) {
        return emTransacao(true, origem -> {
            var em = origem == Origem.TENANT ? entityManagerTenant : entityManagerPlataforma;
            return em.createQuery("""
                    select s.id from UsuarioSessaoModel s
                    where s.revogacaoTokenHash = :hash and s.status = :inativo
                      and s.revogadoEm is not null
                    """, Long.class).setParameter("hash", prova)
                    .setParameter("inativo", StatusEnum.INATIVO).getSingleResultOrNull() != null;
        });
    }

    private Optional<UsuarioSessaoModel> bloquearLogout(Origem origem, String hash, byte[] revogacao) {
        if (revogacao == null) {
            return buscarSessaoParaAtualizacao(origem, hash).filter(s -> s.correspondeAoCanal(null));
        }
        var em = origem == Origem.TENANT ? entityManagerTenant : entityManagerPlataforma;
        return Optional.ofNullable(em.createQuery("""
                select s from UsuarioSessaoModel s
                where s.revogacaoTokenHash = :hash and s.status = :ativo
                """, UsuarioSessaoModel.class)
                .setParameter("hash", revogacao).setParameter("ativo", StatusEnum.ATIVO)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResultOrNull())
                .filter(s -> s.correspondeAoCanal(revogacao));
    }

    private void encerrar(String hash, byte[] revogacao) {
        if (revogacao != null) exigirTransacaoPropria();
        if (produtorLogout != null && contextoOrigem.getOrigem() == Origem.TENANT) {
            revogarLogoutComDiario(hash, revogacao);
            return;
        }
        emTransacao(false, origem -> {
            UsuarioSessaoModel sessao = bloquearLogout(origem, hash, revogacao)
                    .orElseThrow(() -> new RefreshTokenException("Refresh token invalido."));
            sessao.revogar(sessao.getUsuario().getId(), "LOGOUT");
            return null;
        });

    }
    
    private void revogarLogoutComDiario(String hash, byte[] revogacao) {
        exigirTransacaoPropria();
        long tenant = contextoTenant.getIdTenant();
        String criterio = revogacao == null ? "refresh_token_hash = :hash AND revogacao_token_hash IS NULL"
                : "revogacao_token_hash = :hash";
        Object[] alvo = leituraTenant.execute(status -> (Object[]) entityManagerTenant.createNativeQuery("""
                SELECT id, id_usuario, geracao_seguranca FROM usuario_sessao
                WHERE %s AND status = :ativo
                """.formatted(criterio)).setParameter("hash", revogacao == null ? hash : revogacao).setParameter("ativo", StatusEnum.ATIVO.ordinal()).getSingleResultOrNull());
        if (alvo == null || !(alvo[2] instanceof Number geracao) || geracao.longValue() <= 0) {
            throw refreshInvalido();
        }
        long sessaoId = ((Number) alvo[0]).longValue();
        long usuario = ((Number) alvo[1]).longValue();
        var evento = produtorLogout.reservar(tenant, usuario, sessaoId, geracao.longValue());
        String recibo = produtorLogout.recibo(evento);
        escritaTenant.executeWithoutResult(status -> {
            var sessao = bloquearLogout(Origem.TENANT, hash, revogacao).orElseThrow(UsuarioSessaoService::refreshInvalido);
            if (!sessao.getId().equals(sessaoId) || !sessao.getUsuario().getId().equals(usuario)
                    || contextoTenant.getIdTenant() != tenant
                    || entityManagerTenant.createNativeQuery("""
                            SELECT id FROM usuario_sessao WHERE id = :id AND geracao_seguranca = :geracao
                            """).setParameter("id", sessaoId).setParameter("geracao", geracao.longValue())
                            .getSingleResultOrNull() == null) {
                throw refreshInvalido();
            }
            sessao.revogar(usuario, "LOGOUT");
            gravarReciboRevogacao(evento, recibo);
        });
        produtorLogout.confirmar(evento, recibo);
    }

    private boolean reciboRevogacaoGravado(
            com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento evento, String recibo) {
        byte[] id = java.nio.ByteBuffer.allocate(16).putLong(evento.id().getMostSignificantBits())
                .putLong(evento.id().getLeastSignificantBits()).array();
        byte[] observado = (byte[]) entityManagerTenant.createNativeQuery("""
                SELECT recibo_sha256 FROM tenant_recibo_revogacao_sessao
                WHERE evento_id = :evento AND tenant_id = :tenant AND sessao_id = :sessao
                  AND usuario_id = :usuario AND geracao = :geracao FOR SHARE
                """).setParameter("evento", id).setParameter("tenant", evento.tenant())
                .setParameter("sessao", evento.relacionado()).setParameter("usuario", evento.alvo())
                .setParameter("geracao", evento.revisao()).getSingleResultOrNull();
        return observado != null && java.security.MessageDigest.isEqual(observado,
                java.util.HexFormat.of().parseHex(recibo));
    }

    private void gravarReciboRevogacao(
            com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento evento, String recibo) {
        byte[] id = java.nio.ByteBuffer.allocate(16).putLong(evento.id().getMostSignificantBits())
                .putLong(evento.id().getLeastSignificantBits()).array();
        if (entityManagerTenant.createNativeQuery("""
                INSERT INTO tenant_recibo_revogacao_sessao
                    (evento_id, tenant_id, sessao_id, usuario_id, geracao, recibo_sha256)
                VALUES (:evento, :tenant, :sessao, :usuario, :geracao, :recibo)
                """).setParameter("evento", id).setParameter("tenant", evento.tenant())
                .setParameter("sessao", evento.relacionado()).setParameter("usuario", evento.alvo())
                .setParameter("geracao", evento.revisao()).setParameter("recibo", java.util.HexFormat.of().parseHex(recibo))
                .executeUpdate() != 1) {
            throw new IllegalStateException("Recibo empresarial de revogacao nao gravado.");
        }
    }

    public boolean accessTokenEstaAtivo(String accessTokenJti) {
        if (!StringUtils.hasText(accessTokenJti)) {
            return false;
        }

        return emTransacao(true, origem -> switch (origem) {
            case PLATAFORMA -> sessoesPlataforma.existsByAccessTokenJtiAndStatus(accessTokenJti, StatusEnum.ATIVO);
            case TENANT -> entityManagerTenant.createNativeQuery("""
                    SELECT sessao.id FROM usuario_sessao sessao
                    JOIN tenant_seguranca_sessao controle ON controle.id = 1
                        AND controle.geracao = sessao.geracao_seguranca
                    WHERE controle.tenant_id = :tenant AND controle.emissao_bloqueada = FALSE
                      AND sessao.status = :ativo AND sessao.access_token_jti = :jti
                    """).setParameter("tenant", contextoTenant.getIdTenant())
                    .setParameter("ativo", StatusEnum.ATIVO.ordinal()).setParameter("jti", accessTokenJti)
                    .getSingleResultOrNull() != null;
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