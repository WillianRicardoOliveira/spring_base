package com.empresa.erp.domain.acesso.usuarioSessao.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.empresa.erp.core.exception.RefreshTokenException;
import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.record.TokenGeradoSecurity;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;
import com.empresa.erp.domain.acesso.usuarioSessao.model.UsuarioSessaoModel;
import com.empresa.erp.domain.acesso.usuarioSessao.repository.UsuarioSessaoRepository;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.plataforma.acesso.usuarioSessao.repository.UsuarioSessaoPlataformaRepository;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;

class UsuarioSessaoServiceTest {

    private static final String REFRESH_EXTERNO = "refresh-externo";
    private final EntityManager entityManagerPlataforma = mock(EntityManager.class);
    private final EntityManager entityManagerTenant = mock(EntityManager.class);

    @SuppressWarnings("unchecked")
    private final TypedQuery<Object[]> projecaoExterna = mock(TypedQuery.class, RETURNS_SELF);

    private final jakarta.persistence.Query credencialBloqueada = mock(jakarta.persistence.Query.class, RETURNS_SELF);
    private final jakarta.persistence.Query geracaoInicial = mock(jakarta.persistence.Query.class, RETURNS_SELF);
    private final jakarta.persistence.Query geracaoBloqueada = mock(jakarta.persistence.Query.class, RETURNS_SELF);
    private final jakarta.persistence.Query sessaoDaGeracao = mock(jakarta.persistence.Query.class, RETURNS_SELF);

    private UsuarioSessaoRepository repository;
    private TokenSecurity tokenSecurity;
    private UsuarioSessaoPlataformaRepository sessoesPlataforma;
    private PlatformTransactionManager transacaoPlataforma;
    private PlatformTransactionManager transacaoTenant;
    private UsuarioSessaoService service;

    @BeforeEach
    void setUp() {
        when(entityManagerPlataforma.createQuery(contains("sessao.idVinculoExterno is not null"), eq(Object[].class)))
                .thenReturn(projecaoExterna);
        when(entityManagerTenant.createQuery(contains("sessao.idVinculoExterno is not null"), eq(Object[].class)))
                .thenReturn(projecaoExterna);
        repository = mock(UsuarioSessaoRepository.class);
        sessoesPlataforma = mock(UsuarioSessaoPlataformaRepository.class);
        tokenSecurity = mock(TokenSecurity.class);
        transacaoPlataforma = mock(PlatformTransactionManager.class);
        transacaoTenant = mock(PlatformTransactionManager.class);
        when(transacaoPlataforma.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(chamada -> new SimpleTransactionStatus());
        when(transacaoTenant.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(chamada -> new SimpleTransactionStatus());

        var tenant = new ContextoTenant();
        tenant.definir(9L);
        var origem = new ContextoOrigemPersistencia(tenant);
        origem.definirTenant();
        configurarServico(origem);
        ReflectionTestUtils.setField(service, "contextoTenant", tenant);
        when(entityManagerTenant.isJoinedToTransaction()).thenReturn(true);
        when(entityManagerTenant.createNativeQuery(argThat(sql -> sql != null && sql.contains("SELECT geracao")
                && !sql.contains("FOR SHARE")))).thenReturn(geracaoInicial);
        when(entityManagerTenant.createNativeQuery(argThat(sql -> sql != null && sql.contains("SELECT geracao")
                && sql.contains("FOR SHARE")))).thenReturn(geracaoBloqueada);
        when(entityManagerTenant.createNativeQuery(contains("SET geracao_seguranca"))).thenReturn(sessaoDaGeracao);
        when(entityManagerTenant.createNativeQuery(contains("WHERE id = :id AND geracao_seguranca =")))
                .thenReturn(sessaoDaGeracao);
        when(entityManagerTenant.createNativeQuery(contains("SELECT senha, revisao_credencial FROM usuario"))).thenReturn(credencialBloqueada);
        when(credencialBloqueada.getSingleResultOrNull()).thenReturn(new Object[]{"senha-criptografada", 1L});
        when(geracaoInicial.getSingleResultOrNull()).thenReturn(1L);
        when(geracaoBloqueada.getSingleResultOrNull()).thenReturn(1L);
        when(sessaoDaGeracao.getSingleResultOrNull()).thenReturn(1L);
        when(sessaoDaGeracao.executeUpdate()).thenReturn(1);
    }

    @Test
    @DisplayName("Deve criar sessao salvando apenas hash do refresh token")
    void deveCriarSessaoSalvandoApenasHashDoRefreshToken() {
        var usuario = criarUsuario(1L, "admin@futuro.com");

        String refreshToken = service.criarSessao(usuario, "jti-access", "127.0.0.1", "Postman", service.capturarGeracaoDeAutenticacao());

        ArgumentCaptor<UsuarioSessaoModel> captor = ArgumentCaptor.forClass(UsuarioSessaoModel.class);
        verify(repository).save(captor.capture());
        verify(transacaoTenant).getTransaction(argThat(definicao -> !definicao.isReadOnly()));
        verifyNoInteractions(transacaoPlataforma, sessoesPlataforma);

        UsuarioSessaoModel sessao = captor.getValue();

        assertThat(refreshToken).isNotBlank();
        assertThat(sessao.getUsuario()).isEqualTo(usuario);
        assertThat(sessao.getRefreshTokenHash()).isNotBlank();
        assertThat(sessao.getRefreshTokenHash()).isNotEqualTo(refreshToken);
        assertThat(sessao.getAccessTokenJti()).isEqualTo("jti-access");
        assertThat(sessao.getIp()).isEqualTo("127.0.0.1");
        assertThat(sessao.getUserAgent()).isEqualTo("Postman");
        assertThat(sessao.getStatus()).isEqualTo(StatusEnum.ATIVO);
        assertThat(sessao.estaAtiva()).isTrue();
    }

    @Test
    @DisplayName("Deve renovar sessao com sucesso")
    void deveRenovarSessaoComSucesso() {
        usarPlataforma();
        var usuario = criarUsuario(1L, "admin@futuro.com");
        String refreshTokenAtual = "refresh-token-atual";
        String refreshTokenHashAtual = service.gerarHash(refreshTokenAtual);

        var sessao = criarSessao(usuario, refreshTokenHashAtual, "jti-antigo");

        when(sessoesPlataforma.findByRefreshTokenHashAndStatus(refreshTokenHashAtual, StatusEnum.ATIVO))
                .thenReturn(Optional.of(sessao));
        when(tokenSecurity.gerarTokenComJti(usuario))
                .thenReturn(new TokenGeradoSecurity("novo-jwt-token", "novo-jti"));

        var resultado = service.renovarSessao(refreshTokenAtual);

        assertThat(sessao.getIdVinculoExterno()).isNull();
        assertThat(resultado.token()).isEqualTo("novo-jwt-token");
        assertThat(resultado.refreshToken()).isNotBlank();
        assertThat(resultado.refreshToken()).isNotEqualTo(refreshTokenAtual);
        assertThat(sessao.getRefreshTokenHash()).isEqualTo(service.gerarHash(resultado.refreshToken()));
        assertThat(sessao.getAccessTokenJti()).isEqualTo("novo-jti");
        assertThat(sessao.getStatus()).isEqualTo(StatusEnum.ATIVO);
        assertThat(sessao.estaAtiva()).isTrue();

        verify(sessoesPlataforma).findByRefreshTokenHashAndStatus(refreshTokenHashAtual, StatusEnum.ATIVO);
        verify(tokenSecurity).gerarTokenComJti(usuario);
    }

    @Test
    @DisplayName("Deve revogar sessao com sucesso")
    void deveRevogarSessaoComSucesso() {
        usarPlataforma();
        var usuario = criarUsuario(1L, "admin@futuro.com");
        String refreshToken = "refresh-token-logout";
        String refreshTokenHash = service.gerarHash(refreshToken);
        var sessao = criarSessao(usuario, refreshTokenHash, "jti-atual");

        when(sessoesPlataforma.findByRefreshTokenHashAndStatus(refreshTokenHash, StatusEnum.ATIVO))
                .thenReturn(Optional.of(sessao));

        service.revogarSessao(refreshToken);

        assertThat(sessao.getStatus()).isEqualTo(StatusEnum.INATIVO);
        assertThat(sessao.getRevogadoEm()).isNotNull();
        assertThat(sessao.getRevogadoPor()).isEqualTo(1L);
        assertThat(sessao.getMotivoRevogacao()).isEqualTo("LOGOUT");
        assertThat(sessao.estaAtiva()).isFalse();

        verify(sessoesPlataforma).findByRefreshTokenHashAndStatus(refreshTokenHash, StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Deve bloquear o lote empresarial sem produtor autorizado")
    void deveBloquearLoteEmpresarialSemProdutor() {
        assertThatThrownBy(() -> service.revogarSessoesDoUsuario(1L, 99L, "ALTERACAO_SENHA"))
                .isInstanceOf(IllegalStateException.class);
        verify(repository, never()).findAllByUsuarioIdAndStatus(1L, StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Deve revogar sessoes expiradas")
    void deveRevogarSessoesExpiradas() {
        var contextoInterno = new ContextoTenant();
        configurarServico(new ContextoOrigemPersistencia(contextoInterno));
        ReflectionTestUtils.setField(service, "contextoTenant", contextoInterno);
        var usuario = criarUsuario(1L, "admin@futuro.com");

        var primeiraSessao = new UsuarioSessaoModel(
                usuario,
                "hash-expirado-1",
                "jti-1",
                LocalDateTime.now().minusDays(1),
                "127.0.0.1",
                "Postman"
        );

        var segundaSessao = new UsuarioSessaoModel(
                usuario,
                "hash-expirado-2",
                "jti-2",
                LocalDateTime.now().minusHours(1),
                "127.0.0.1",
                "Postman"
        );

        when(repository.findAllByExpiraEmBeforeAndStatus(
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.eq(StatusEnum.ATIVO)
        )).thenReturn(List.of(primeiraSessao, segundaSessao));

        ReflectionTestUtils.setField(primeiraSessao, "id", 1L);
        ReflectionTestUtils.setField(segundaSessao, "id", 2L);
        service.revogarSessoesExpiradasTenant(9L);
        var ordem = inOrder(entityManagerTenant);
        ordem.verify(entityManagerTenant).refresh(primeiraSessao, LockModeType.PESSIMISTIC_WRITE);
        ordem.verify(entityManagerTenant).refresh(segundaSessao, LockModeType.PESSIMISTIC_WRITE);
        verifyNoInteractions(transacaoPlataforma, sessoesPlataforma);
        assertThatThrownBy(contextoInterno::getIdTenant).isInstanceOf(ValidacaoException.class);

        assertThat(primeiraSessao.getStatus()).isEqualTo(StatusEnum.INATIVO);
        assertThat(primeiraSessao.getRevogadoPor()).isEqualTo(0L);
        assertThat(primeiraSessao.getMotivoRevogacao()).isEqualTo("REFRESH_TOKEN_EXPIRADO");

        assertThat(segundaSessao.getStatus()).isEqualTo(StatusEnum.INATIVO);
        assertThat(segundaSessao.getRevogadoPor()).isEqualTo(0L);
        assertThat(segundaSessao.getMotivoRevogacao()).isEqualTo("REFRESH_TOKEN_EXPIRADO");

        verify(repository).findAllByExpiraEmBeforeAndStatus(
                org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                org.mockito.ArgumentMatchers.eq(StatusEnum.ATIVO)
        );
    }

    @Test
    @DisplayName("Deve bloquear revogacao de sessoes sem usuario")
    void deveBloquearRevogacaoDeSessoesSemUsuario() {
        assertThatThrownBy(() -> service.revogarSessoesDoUsuario(null, 99L, "ALTERACAO_SENHA"))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Usuario obrigatorio.");
    }

    @Test
    @DisplayName("Deve bloquear revogacao de sessoes sem usuario responsavel")
    void deveBloquearRevogacaoDeSessoesSemUsuarioResponsavel() {
        assertThatThrownBy(() -> service.revogarSessoesDoUsuario(1L, null, "ALTERACAO_SENHA"))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Usuario responsavel obrigatorio.");
    }

    @Test
    @DisplayName("Deve bloquear revogacao de sessoes sem motivo")
    void deveBloquearRevogacaoDeSessoesSemMotivo() {
        assertThatThrownBy(() -> service.revogarSessoesDoUsuario(1L, 99L, " "))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Motivo da revogacao obrigatorio.");
    }

    @Test
    @DisplayName("Deve bloquear revogacao com refresh token nulo")
    void deveBloquearRevogacaoComRefreshTokenNulo() {
        assertThatThrownBy(() -> service.revogarSessao(null))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Refresh token obrigatorio.");
    }

    @Test
    @DisplayName("Deve bloquear revogacao com refresh token em branco")
    void deveBloquearRevogacaoComRefreshTokenEmBranco() {
        assertThatThrownBy(() -> service.revogarSessao(" "))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Refresh token obrigatorio.");
    }

    @Test
    @DisplayName("Deve bloquear revogacao com refresh token invalido")
    void deveBloquearRevogacaoComRefreshTokenInvalido() {
        usarPlataforma();
        String refreshToken = "refresh-token-invalido";
        String refreshTokenHash = service.gerarHash(refreshToken);

        when(sessoesPlataforma.findByRefreshTokenHashAndStatus(refreshTokenHash, StatusEnum.ATIVO))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.revogarSessao(refreshToken))
                .isInstanceOf(RefreshTokenException.class)
                .hasMessage("Refresh token invalido.");
    }

    @Test
    @DisplayName("Deve bloquear renovacao com refresh token nulo")
    void deveBloquearRenovacaoComRefreshTokenNulo() {
        assertThatThrownBy(() -> service.renovarSessao(null))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Refresh token obrigatorio.");
    }

    @Test
    @DisplayName("Deve bloquear renovacao com refresh token em branco")
    void deveBloquearRenovacaoComRefreshTokenEmBranco() {
        assertThatThrownBy(() -> service.renovarSessao(" "))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Refresh token obrigatorio.");
    }

    @Test
    @DisplayName("Deve bloquear renovacao com refresh token invalido")
    void deveBloquearRenovacaoComRefreshTokenInvalido() {
        usarPlataforma();
        String refreshToken = "refresh-token-invalido";
        String refreshTokenHash = service.gerarHash(refreshToken);

        when(sessoesPlataforma.findByRefreshTokenHashAndStatus(refreshTokenHash, StatusEnum.ATIVO))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.renovarSessao(refreshToken))
                .isInstanceOf(RefreshTokenException.class)
                .hasMessage("Refresh token invalido.");
    }

    @Test
    @DisplayName("Deve bloquear renovacao com refresh token expirado")
    void deveBloquearRenovacaoComRefreshTokenExpirado() {
        usarPlataforma();
        var usuario = criarUsuario(1L, "admin@futuro.com");
        String refreshToken = "refresh-token-expirado";
        String refreshTokenHash = service.gerarHash(refreshToken);

        var sessao = new UsuarioSessaoModel(
                usuario,
                refreshTokenHash,
                "jti-antigo",
                LocalDateTime.now().minusMinutes(1),
                "127.0.0.1",
                "Postman"
        );

        when(sessoesPlataforma.findByRefreshTokenHashAndStatus(refreshTokenHash, StatusEnum.ATIVO))
                .thenReturn(Optional.of(sessao));

        assertThatThrownBy(() -> service.renovarSessao(refreshToken))
                .isInstanceOf(RefreshTokenException.class)
                .hasMessage("Refresh token expirado ou revogado.");
    }

    @Test
    @DisplayName("Deve gerar refresh tokens diferentes")
    void deveGerarRefreshTokensDiferentes() {
        var usuario = criarUsuario(1L, "admin@futuro.com");

        String primeiroToken = service.criarSessao(usuario, "jti-1", "127.0.0.1", "Postman", service.capturarGeracaoDeAutenticacao());
        String segundoToken = service.criarSessao(usuario, "jti-2", "127.0.0.1", "Postman", service.capturarGeracaoDeAutenticacao());

        assertThat(primeiroToken).isNotEqualTo(segundoToken);
    }

    @Test
    @DisplayName("Deve gerar o mesmo hash para o mesmo refresh token")
    void deveGerarMesmoHashParaMesmoRefreshToken() {
        String primeiroHash = service.gerarHash("refresh-token-teste");
        String segundoHash = service.gerarHash("refresh-token-teste");

        assertThat(primeiroHash).isEqualTo(segundoHash);
    }

    @Test
    @DisplayName("Deve gerar hashes diferentes para refresh tokens diferentes")
    void deveGerarHashesDiferentesParaRefreshTokensDiferentes() {
        String primeiroHash = service.gerarHash("refresh-token-1");
        String segundoHash = service.gerarHash("refresh-token-2");

        assertThat(primeiroHash).isNotEqualTo(segundoHash);
    }

    @Test
    @DisplayName("Deve bloquear configuracao sem expiracao do refresh token")
    void deveBloquearConfiguracaoSemExpiracaoDoRefreshToken() {
        ReflectionTestUtils.setField(service, "refreshTokenExpirationDays", null);

        assertThatThrownBy(() -> service.validarConfiguracao())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("api.security.refresh-token.expiration-days deve ser configurado com no minimo 1 dia");
    }

    @Test
    @DisplayName("Deve aceitar configuracao valida de expiracao do refresh token")
    void deveAceitarConfiguracaoValidaDeExpiracaoDoRefreshToken() {
        ReflectionTestUtils.setField(service, "refreshTokenExpirationDays", 7L);

        service.validarConfiguracao();
    }

    @Test
    @DisplayName("Deve retornar true quando access token estiver ativo")
    void deveRetornarTrueQuandoAccessTokenEstiverAtivo() {
        when(entityManagerTenant.createNativeQuery(contains("controle.geracao = sessao.geracao_seguranca")))
                .thenReturn(sessaoDaGeracao);
        when(sessaoDaGeracao.getSingleResultOrNull()).thenReturn(true ? 1L : null);

        boolean resultado = service.accessTokenEstaAtivo("jti-ativo");

        assertThat(resultado).isTrue();

        verify(entityManagerTenant).createNativeQuery(contains("controle.geracao = sessao.geracao_seguranca"));
    }

    @Test
    @DisplayName("Deve retornar false quando access token nao estiver ativo")
    void deveRetornarFalseQuandoAccessTokenNaoEstiverAtivo() {
        when(entityManagerTenant.createNativeQuery(contains("controle.geracao = sessao.geracao_seguranca")))
                .thenReturn(sessaoDaGeracao);
        when(sessaoDaGeracao.getSingleResultOrNull()).thenReturn(false ? 1L : null);

        boolean resultado = service.accessTokenEstaAtivo("jti-inativo");

        assertThat(resultado).isFalse();

        verify(entityManagerTenant).createNativeQuery(contains("controle.geracao = sessao.geracao_seguranca"));
        verify(transacaoTenant).getTransaction(argThat(definicao -> definicao.isReadOnly()));
        verifyNoInteractions(transacaoPlataforma, sessoesPlataforma);
    }

    @Test
    @DisplayName("Deve retornar false quando jti nao for informado")
    void deveRetornarFalseQuandoJtiNaoForInformado() {
        boolean resultadoNulo = service.accessTokenEstaAtivo(null);
        boolean resultadoBranco = service.accessTokenEstaAtivo(" ");

        assertThat(resultadoNulo).isFalse();
        assertThat(resultadoBranco).isFalse();
    }
    
    @Test
    void validaNaPlataformaSemConsultarTenantMesmoQuandoJtiNaoExiste() {
        usarPlataforma();
        when(sessoesPlataforma.existsByAccessTokenJtiAndStatus("jti", StatusEnum.ATIVO))
                .thenReturn(false);

        assertThat(service.accessTokenEstaAtivo("jti")).isFalse();

        verify(transacaoPlataforma).getTransaction(argThat(definicao -> definicao.isReadOnly()));
        verify(sessoesPlataforma).existsByAccessTokenJtiAndStatus("jti", StatusEnum.ATIVO);
        verifyNoInteractions(transacaoTenant, repository);
    }

    @Test
    void salvaSessaoDaPlataformaSomenteNaUnidadeCentral() {
        usarPlataforma();
        var usuario = criarUsuario(1L, "admin@futuro.com");
        var consulta = credencialPlataforma(usuario.getSenha());
        service.criarSessao(usuario, "jti", null, null);

        var ordem = inOrder(transacaoPlataforma, consulta, sessoesPlataforma);
        ordem.verify(transacaoPlataforma).getTransaction(argThat(definicao -> !definicao.isReadOnly()));
        ordem.verify(consulta).getSingleResultOrNull();
        ordem.verify(sessoesPlataforma).save(any(UsuarioSessaoModel.class));
        verify(consulta).setParameter("id", usuario.getId());
        verify(consulta).setParameter("ativo", StatusEnum.ATIVO.ordinal());
        verifyNoInteractions(transacaoTenant, repository);
    }

    @Test
    void recusaSessaoCentralQuandoASenhaAutenticadaMudou() {
        usarPlataforma();
        credencialPlataforma("outra-credencial");
        assertThatThrownBy(() -> service.criarSessao(criarUsuario(1L, "admin@futuro.com"), "jti", null, null))
                .isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
        verifyNoInteractions(sessoesPlataforma, transacaoTenant, repository);
    }

    @Test
    void recusaSessaoCentralSemUsuarioAtivo() {
        usarPlataforma();
        credencialPlataforma(null);
        assertThatThrownBy(() -> service.criarSessao(criarUsuario(1L, "admin@futuro.com"), "jti", null, null))
                .isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
        verifyNoInteractions(sessoesPlataforma, transacaoTenant, repository);
    }

    private Query credencialPlataforma(String senha) {
        var consulta = mock(Query.class, org.mockito.Mockito.RETURNS_SELF);
        when(entityManagerPlataforma.createNativeQuery(contains("status = :ativo FOR SHARE"))).thenReturn(consulta);
        when(consulta.getSingleResultOrNull()).thenReturn(senha);
        return consulta;
    }

    @Test
    void rejeitaOperacaoSemOrigemInclusiveEmChamadaForaDeRequisicao() {
        configurarServico(new ContextoOrigemPersistencia(new ContextoTenant()));

        assertThatThrownBy(() -> service.accessTokenEstaAtivo("jti"))
                .isInstanceOf(ValidacaoException.class);
        assertThatThrownBy(service::revogarSessoesExpiradas)
                .isInstanceOf(ValidacaoException.class);

        verifyNoInteractions(transacaoPlataforma, transacaoTenant, sessoesPlataforma, repository);
    }

    @Test
    void rejeitaOrigemPlataformaQuePassouATerTenant() {
        var tenant = new ContextoTenant();
        var origem = new ContextoOrigemPersistencia(tenant);
        origem.definirPlataforma();
        tenant.definir(9L);
        configurarServico(origem);

        assertThatThrownBy(() -> service.renovarSessao("refresh"))
                .isInstanceOf(ValidacaoException.class);

        verifyNoInteractions(transacaoPlataforma, transacaoTenant, sessoesPlataforma, repository);
    }

    @Test
    void renovaSessaoExternaNaOrdemVinculoUsuarioSessaoECommit() {
        var dados = prepararRenovacaoExterna(FalhaExterna.NENHUMA);
        when(tokenSecurity.gerarTokenComJti(dados.usuario()))
                .thenReturn(new TokenGeradoSecurity("jwt-novo", "jti-novo"));

        var resultado = service.renovarSessao(REFRESH_EXTERNO);

        var ordem = inOrder(transacaoTenant, entityManagerTenant, tokenSecurity);
        ordem.verify(transacaoTenant).getTransaction(any(TransactionDefinition.class));
        ordem.verify(entityManagerTenant).refresh(dados.vinculo(), LockModeType.PESSIMISTIC_WRITE);
        ordem.verify(entityManagerTenant).refresh(dados.usuario(), LockModeType.PESSIMISTIC_WRITE);
        ordem.verify(entityManagerTenant).refresh(dados.sessao(), LockModeType.PESSIMISTIC_WRITE);
        ordem.verify(tokenSecurity).gerarTokenComJti(dados.usuario());
        ordem.verify(transacaoTenant).commit(any());
        assertThat(resultado.token()).isEqualTo("jwt-novo");
        assertThat(dados.sessao().getRefreshTokenHash()).isEqualTo(service.gerarHash(resultado.refreshToken()));
        assertThat(dados.sessao().getIdVinculoExterno()).isEqualTo(12L);
        verifyNoInteractions(transacaoPlataforma, entityManagerPlataforma, sessoesPlataforma);
    }

    @ParameterizedTest
    @EnumSource(value = FalhaExterna.class, names = "NENHUMA", mode = EnumSource.Mode.EXCLUDE)
    void rejeitaRenovacaoExternaQuandoEstadoRelidoNaoPermite(FalhaExterna falha) {
        var dados = prepararRenovacaoExterna(falha);
        var leitura = new SimpleTransactionStatus(true);
        var escrita = new SimpleTransactionStatus(true);
        when(transacaoTenant.getTransaction(argThat(definicao -> definicao != null && definicao.isReadOnly())))
                .thenReturn(leitura);
        when(transacaoTenant.getTransaction(argThat(definicao -> definicao != null && !definicao.isReadOnly())))
                .thenReturn(escrita);

        assertThatThrownBy(() -> service.renovarSessao(REFRESH_EXTERNO))
                .isInstanceOf(RefreshTokenException.class);

        verify(transacaoTenant).commit(leitura);
        verify(transacaoTenant).rollback(escrita);
        verify(transacaoTenant, never()).commit(escrita);
        verifyNoInteractions(tokenSecurity, transacaoPlataforma, entityManagerPlataforma, sessoesPlataforma);
        if (falha == FalhaExterna.HASH_ALTERADO) {
            verify(entityManagerTenant).refresh(dados.sessao(), LockModeType.PESSIMISTIC_WRITE);
            assertThat(dados.sessao().getRefreshTokenHash()).isEqualTo("hash-atualizado");
        }
    }

    private DadosExternos prepararRenovacaoExterna(FalhaExterna falha) {
        var instante = Instant.now();
        var usuario = criarUsuario(1L, "admin@futuro.com");
        var vinculo = new UsuarioIdentidadeExternaModel(1L, "https://idp.teste", "sub", 1L, instante);
        ReflectionTestUtils.setField(vinculo, "id", 12L);
        String hash = service.gerarHash(REFRESH_EXTERNO);
        var sessao = UsuarioSessaoModel.criarComIdentidadeExterna(
                usuario, vinculo, hash, "jti", LocalDateTime.now().plusDays(1), null, null
        );

        when(projecaoExterna.getSingleResultOrNull())
                .thenReturn(new Object[]{21L, 1L, 12L});
        when(entityManagerTenant.find(UsuarioIdentidadeExternaModel.class, 12L)).thenReturn(vinculo);
        when(entityManagerTenant.find(UsuarioModel.class, 1L)).thenReturn(usuario);
        when(entityManagerTenant.find(UsuarioSessaoModel.class, 21L)).thenReturn(sessao);
        when(transacaoTenant.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus(true));

        switch (falha) {
            case NENHUMA -> { }
            case VINCULO_REVOGADO -> doAnswer(invocacao -> {
                vinculo.revogar(1L, "REVOGADO", instante);
                return null;
            }).when(entityManagerTenant).refresh(vinculo, LockModeType.PESSIMISTIC_WRITE);
            case USUARIO_INATIVO -> doAnswer(invocacao -> {
                ReflectionTestUtils.setField(usuario, "status", StatusEnum.INATIVO);
                return null;
            }).when(entityManagerTenant).refresh(usuario, LockModeType.PESSIMISTIC_WRITE);
            case HASH_ALTERADO -> doAnswer(invocacao -> {
                sessao.atualizarRefreshToken("hash-atualizado", "jti-concorrente", LocalDateTime.now().plusDays(1));
                return null;
            }).when(entityManagerTenant).refresh(sessao, LockModeType.PESSIMISTIC_WRITE);
            case SESSAO_INVALIDA -> doAnswer(invocacao -> {
                sessao.revogar(1L, "LOGOUT");
                return null;
            }).when(entityManagerTenant).refresh(sessao, LockModeType.PESSIMISTIC_WRITE);
        }
        return new DadosExternos(usuario, vinculo, sessao);
    }

    private enum FalhaExterna {
        NENHUMA, VINCULO_REVOGADO, USUARIO_INATIVO, HASH_ALTERADO, SESSAO_INVALIDA
    }

    private record DadosExternos(
            UsuarioModel usuario, UsuarioIdentidadeExternaModel vinculo, UsuarioSessaoModel sessao
    ) {
    }

    private void usarPlataforma() {
        var origem = new ContextoOrigemPersistencia(new ContextoTenant());
        origem.definirPlataforma();
        configurarServico(origem);
    }

    @Test
    @SuppressWarnings("unchecked")
    void logoutWebAposRotacaoBloqueiaASessaoOriginalSemUsarORefreshAnterior() {
        usarPlataforma();
        var usuario = criarUsuario(1L, "usuario@example.invalid");
        var sessao = criarSessao(usuario, service.gerarHash("anterior"), "jti");
        byte[] prova = new byte[32];
        sessao.vincularRevogacao(prova);
        when(sessoesPlataforma.findByRefreshTokenHashAndStatus(service.gerarHash("anterior"), StatusEnum.ATIVO))
                .thenReturn(Optional.of(sessao));
        when(tokenSecurity.gerarTokenComJti(usuario)).thenReturn(new TokenGeradoSecurity("jwt", "novo"));
        var renovada = service.renovarSessao("anterior", prova);
        assertThat(renovada.refreshToken()).isNotEqualTo("anterior");
        TypedQuery<UsuarioSessaoModel> busca = mock(TypedQuery.class, RETURNS_SELF);
        when(entityManagerPlataforma.createQuery(contains("s.revogacaoTokenHash"), eq(UsuarioSessaoModel.class)))
                .thenReturn(busca);
        when(busca.getSingleResultOrNull()).thenReturn(sessao);
        service.revogarSessaoWeb(prova);
        verify(busca).setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        assertThat(sessao.estaAtiva()).isFalse();
        when(sessoesPlataforma.findByRefreshTokenHashAndStatus(sessao.getRefreshTokenHash(), StatusEnum.ATIVO))
                .thenReturn(Optional.of(sessao));
        assertThatThrownBy(() -> service.renovarSessao(renovada.refreshToken(), prova))
                .isInstanceOf(RefreshTokenException.class);
    }

    @Test
    void recusaDowngradeETrocaDaProvaSemAlterarSessao() {
        usarPlataforma();
        var sessao = criarSessao(criarUsuario(1L, "usuario@example.invalid"), service.gerarHash("web"), "jti");
        var prova = new byte[32];
        sessao.vincularRevogacao(prova);
        prova[0] = 1;
        when(sessoesPlataforma.findByRefreshTokenHashAndStatus(service.gerarHash("web"), StatusEnum.ATIVO))
                .thenReturn(Optional.of(sessao));
        assertThatThrownBy(() -> service.renovarSessao("web")).isInstanceOf(RefreshTokenException.class);
        assertThatThrownBy(() -> service.renovarSessao("web", prova)).isInstanceOf(RefreshTokenException.class);
        assertThatThrownBy(() -> service.revogarSessao("web")).isInstanceOf(RefreshTokenException.class);
        assertThat(sessao.estaAtiva()).isTrue();
        assertThat(sessao.getAccessTokenJti()).isEqualTo("jti");
        verifyNoInteractions(tokenSecurity);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {0, 1})
    @SuppressWarnings("unchecked")
    void reciboERevogacaoCompartilhamTransacaoDoTenant(int inseridos) {
        var produtor = mock(ProdutorLogoutTenant.class);
        ReflectionTestUtils.setField(service, "produtorLogout", produtor);
        var evento = mock(com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento.class);
        when(evento.id()).thenReturn(java.util.UUID.randomUUID());
        when(produtor.reservar(9L, 1L, 7L, 1L)).thenReturn(evento);
        String recibo = "a".repeat(64);
        when(produtor.recibo(evento)).thenReturn(recibo);
        var alvo = mock(jakarta.persistence.Query.class, RETURNS_SELF);
        when(entityManagerTenant.createNativeQuery(contains("WHERE revogacao_token_hash ="))).thenReturn(alvo);
        when(alvo.getSingleResultOrNull()).thenReturn(new Object[]{7L, 1L, 1L});
        var gravacao = mock(jakarta.persistence.Query.class, RETURNS_SELF);
        when(entityManagerTenant.createNativeQuery(contains("INSERT INTO tenant_recibo_revogacao_sessao")))
                .thenReturn(gravacao);
        when(gravacao.executeUpdate()).thenReturn(inseridos);
        var prova = new byte[32];
        var sessao = criarSessao(criarUsuario(1L, "usuario@example.invalid"), "rotacionado", "jti");
        sessao.vincularRevogacao(prova);
        ReflectionTestUtils.setField(sessao, "id", 7L);
        TypedQuery<UsuarioSessaoModel> busca = mock(TypedQuery.class, RETURNS_SELF);
        when(entityManagerTenant.createQuery(contains("s.revogacaoTokenHash"), eq(UsuarioSessaoModel.class)))
                .thenReturn(busca);
        when(busca.getSingleResultOrNull()).thenReturn(sessao);
        if (inseridos == 1) {
            service.revogarSessaoWeb(prova);
            var ordem = inOrder(produtor, busca, gravacao, transacaoTenant);
            ordem.verify(produtor).reservar(9L, 1L, 7L, 1L);
            ordem.verify(busca).setLockMode(LockModeType.PESSIMISTIC_WRITE);
            ordem.verify(gravacao).executeUpdate();
            ordem.verify(transacaoTenant).commit(any());
            ordem.verify(produtor).confirmar(evento, recibo);
        } else {
            assertThatThrownBy(() -> service.revogarSessaoWeb(prova)).isInstanceOf(IllegalStateException.class);
            verify(transacaoTenant).rollback(any());
            verify(produtor, never()).confirmar(any(), any());
        }
        verifyNoInteractions(transacaoPlataforma, entityManagerPlataforma);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejeitaSessaoDivergenteAposReservaSemLogoutAnterior() {
        var produtor = mock(ProdutorLogoutTenant.class);
        ReflectionTestUtils.setField(service, "produtorLogout", produtor);
        var evento = ProdutorLogoutTenant.eventoLogout(9L, 1L, 7L, 1L, 1L);
        when(produtor.reservar(9L, 1L, 7L, 1L)).thenReturn(evento);
        when(produtor.recibo(evento)).thenReturn("a".repeat(64));

        var ativa = mock(Query.class, RETURNS_SELF);
        var inativa = mock(Query.class, RETURNS_SELF);
        when(entityManagerTenant.createNativeQuery(contains("revogacao_token_hash = :hash AND status = :ativo")))
                .thenReturn(ativa);
        when(entityManagerTenant.createNativeQuery(contains("revogacao_token_hash = :hash AND status = :inativo")))
                .thenReturn(inativa);
        when(ativa.getSingleResultOrNull()).thenReturn(new Object[]{7L, 1L, 1L});
        when(inativa.getSingleResultOrNull()).thenReturn(null);

        var prova = new byte[32];
        var sessao = criarSessao(criarUsuario(1L, "usuario@example.invalid"), "rotacionado", "jti");
        sessao.vincularRevogacao(prova);
        ReflectionTestUtils.setField(sessao, "id", 8L);
        TypedQuery<UsuarioSessaoModel> busca = mock(TypedQuery.class, RETURNS_SELF);
        when(entityManagerTenant.createQuery(contains("s.revogacaoTokenHash"), eq(UsuarioSessaoModel.class)))
                .thenReturn(busca);
        when(busca.getSingleResultOrNull()).thenReturn(sessao);

        assertThatThrownBy(() -> service.revogarSessaoWeb(prova)).isInstanceOf(RefreshTokenException.class);

        var ordem = inOrder(ativa, transacaoTenant, produtor, busca, inativa);
        ordem.verify(ativa).getSingleResultOrNull();
        ordem.verify(transacaoTenant).commit(any());
        ordem.verify(produtor).reservar(9L, 1L, 7L, 1L);
        ordem.verify(produtor).recibo(evento);
        ordem.verify(busca).setLockMode(LockModeType.PESSIMISTIC_WRITE);
        ordem.verify(busca).getSingleResultOrNull();
        ordem.verify(transacaoTenant).rollback(any());
        ordem.verify(inativa).setParameter("hash", prova);
        ordem.verify(inativa).getSingleResultOrNull();
        ordem.verify(transacaoTenant).rollback(any());

        assertThat(sessao.getStatus()).isEqualTo(StatusEnum.ATIVO);
        assertThat(sessao.getRevogadoEm()).isNull();
        verify(entityManagerTenant, never()).createNativeQuery(contains("INSERT INTO tenant_recibo_revogacao_sessao"));
        verify(produtor, never()).confirmar(any(), any());
        org.mockito.Mockito.verifyNoMoreInteractions(produtor);
        verifyNoInteractions(transacaoPlataforma, entityManagerPlataforma);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"valido", "ausente", "divergente", "geracao", "diario"})
    void repeticaoEmpresarialExigeReciboDaMesmaGeracaoEConfirmacaoDoDiario(String caso) {
        var produtor = mock(ProdutorLogoutTenant.class);
        ReflectionTestUtils.setField(service, "produtorLogout", produtor);
        var evento = ProdutorLogoutTenant.eventoLogout(9L, 1L, 7L, 1L, 1L);
        String recibo = "a".repeat(64);
        when(produtor.recibo(evento)).thenReturn(recibo);
        var prova = new byte[32];
        var ativa = mock(Query.class, RETURNS_SELF);
        var inativa = mock(Query.class, RETURNS_SELF);
        var leitura = mock(Query.class, RETURNS_SELF);
        when(entityManagerTenant.createNativeQuery(contains("revogacao_token_hash = :hash AND status = :ativo")))
                .thenReturn(ativa);
        when(entityManagerTenant.createNativeQuery(contains("revogacao_token_hash = :hash AND status = :inativo")))
                .thenReturn(inativa);
        when(inativa.getSingleResultOrNull()).thenReturn(new Object[]{7L, 1L, 1L});
        when(entityManagerTenant.createNativeQuery(contains("SELECT recibo_sha256"))).thenReturn(leitura);
        if ("geracao".equals(caso)) when(geracaoBloqueada.getSingleResultOrNull()).thenReturn(2L);
        if (!"ausente".equals(caso)) {
            when(leitura.getSingleResultOrNull()).thenReturn("divergente".equals(caso)
                    ? new byte[32] : java.util.HexFormat.of().parseHex(recibo));
        }
        if ("diario".equals(caso)) {
            org.mockito.Mockito.doThrow(new IllegalStateException("Diario indisponivel"))
                    .when(produtor).confirmar(evento, recibo);
        }
        if ("valido".equals(caso)) {
            service.revogarSessaoWeb(prova);
        } else {
            assertThatThrownBy(() -> service.revogarSessaoWeb(prova)).isInstanceOf(IllegalStateException.class);
        }
        verify(inativa).setParameter("hash", prova);
        if ("valido".equals(caso) || "diario".equals(caso)) {
            var ordem = inOrder(leitura, transacaoTenant, produtor);
            ordem.verify(leitura).getSingleResultOrNull();
            ordem.verify(transacaoTenant).commit(any());
            ordem.verify(produtor).confirmar(evento, recibo);
        } else {
            verify(transacaoTenant).rollback(any());
            verify(produtor, never()).confirmar(any(), any());
        }
        verify(produtor, never()).reservar(9L, 1L, 7L, 1L);
        verify(entityManagerTenant, never()).createNativeQuery(contains("INSERT INTO tenant_recibo_revogacao_sessao"));
        verifyNoInteractions(transacaoPlataforma, entityManagerPlataforma);
    }

    @Test
    @SuppressWarnings("unchecked")
    void repeticaoExigeEvidenciaDaMesmaSessaoRevogada() {
        usarPlataforma();
        TypedQuery<UsuarioSessaoModel> ativa = mock(TypedQuery.class, RETURNS_SELF);
        TypedQuery<Long> encerrada = mock(TypedQuery.class, RETURNS_SELF);
        when(entityManagerPlataforma.createQuery(contains("s.revogacaoTokenHash"), eq(UsuarioSessaoModel.class)))
                .thenReturn(ativa);
        when(entityManagerPlataforma.createQuery(contains("s.revogadoEm is not null"), eq(Long.class)))
                .thenReturn(encerrada);
        when(encerrada.getSingleResultOrNull()).thenReturn(null, 7L);
        byte[] prova = new byte[32];
        assertThatThrownBy(() -> service.revogarSessaoWeb(prova)).isInstanceOf(RefreshTokenException.class);
        service.revogarSessaoWeb(prova);
        verify(encerrada, org.mockito.Mockito.times(2)).setParameter("hash", prova);
        verifyNoInteractions(transacaoTenant, entityManagerTenant);
    }

    private void configurarServico(ContextoOrigemPersistencia origem) {
        service = new UsuarioSessaoService(
                repository, tokenSecurity, sessoesPlataforma, origem,
                transacaoPlataforma, transacaoTenant
        );
        ReflectionTestUtils.setField(service, "refreshTokenExpirationDays", 7L);
        ReflectionTestUtils.setField(service, "entityManagerPlataforma", entityManagerPlataforma);
        ReflectionTestUtils.setField(service, "entityManagerTenant", entityManagerTenant);
    }

    private UsuarioSessaoModel criarSessao(UsuarioModel usuario, String refreshTokenHash, String accessTokenJti) {
        return new UsuarioSessaoModel(
                usuario,
                refreshTokenHash,
                accessTokenJti,
                LocalDateTime.now().plusDays(7),
                "127.0.0.1",
                "Postman"
        );
    }

    private UsuarioModel criarUsuario(Long id, String email) {
        var usuario = new UsuarioModel(new UsuarioRecord(email, "Senha@123"), "senha-criptografada");
        ReflectionTestUtils.setField(usuario, "id", id);
        ReflectionTestUtils.setField(usuario, "revisaoCredencial", 1L);
        return usuario;
    }
    @Test
    void geracaoCapturadaAntesDaSuspensaoNaoPodeGravarSessao() {
        var geracaoAntiga = service.capturarGeracaoDeAutenticacao();
        when(geracaoBloqueada.getSingleResultOrNull()).thenReturn(2L);
        var usuario = criarUsuario(1L, "admin@futuro.com");

        assertThatThrownBy(() -> service.criarSessao(usuario, "jti", null, null, geracaoAntiga))
                .isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
        verifyNoInteractions(repository, sessoesPlataforma);
    }

    @Test
    void senhaValidadaAntesDaTrocaNaoEmiteSessao() {
        var geracao = service.capturarGeracaoDeAutenticacao();
        var usuario = criarUsuario(1L, "admin@futuro.com");
        when(credencialBloqueada.getSingleResultOrNull()).thenReturn(new Object[]{"senha-criptografada", 2L});

        assertThatThrownBy(() -> service.criarSessao(usuario, "jti", null, null, geracao))
                .isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
        verify(repository, never()).save(any());
        verify(transacaoTenant).rollback(any());
    }

    @Test
    void renovacaoNaoEmiteTokenSeGeracaoMudouAposCaptura() {
        when(geracaoBloqueada.getSingleResultOrNull()).thenReturn(2L);
        assertThatThrownBy(() -> service.renovarSessao("refresh-da-geracao-anterior"))
                .isInstanceOf(ValidacaoException.class);
        verifyNoInteractions(tokenSecurity, repository, sessoesPlataforma);
    }

}