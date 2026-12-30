package com.empresa.erp.core.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.empresa.erp.core.exception.SsoAuthenticationException;
import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.record.TokenGeradoSecurity;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.service.ConsultaIdentidadeExternaService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

class AutenticacaoExternaServiceTest {

    private static final String CREDENCIAL = "credencial-sintetica";
    private static final String ISSUER = "https://idp.teste";
    private static final String SUBJECT = "Subject-Exato";
    private final ContextoTenant tenant = new ContextoTenant();
    private final ContextoOrigemPersistencia origem = new ContextoOrigemPersistencia(tenant);
    private final ValidadorCredencialExterna validador = mock(ValidadorCredencialExterna.class);
    private final ConsultaIdentidadeExternaService vinculos = mock(ConsultaIdentidadeExternaService.class);
    private final UsuarioSessaoService sessoes = mock(UsuarioSessaoService.class);
    private final TokenSecurity tokens = mock(TokenSecurity.class);
    private final PlatformTransactionManager txPlataforma = mock(PlatformTransactionManager.class);
    private final PlatformTransactionManager txTenant = mock(PlatformTransactionManager.class);
    private final EntityManager emPlataforma = mock(EntityManager.class);
    private final EntityManager emTenant = mock(EntityManager.class);
    private final AutenticacaoExternaService service = new AutenticacaoExternaService(
            validador, origem, vinculos, sessoes, tokens, txPlataforma, txTenant
    );

    @BeforeEach
    void configurar() {
        ReflectionTestUtils.setField(service, "entityManagerPlataforma", emPlataforma);
        ReflectionTestUtils.setField(service, "entityManagerTenant", emTenant);
        when(txPlataforma.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus(true));
        when(txTenant.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus(true));
    }

    @ParameterizedTest
    @EnumSource(Origem.class)
    void retornaTokensDepoisDoCommitNaUnidadeSelecionada(Origem escolhida) {
        boolean central = escolhida == Origem.PLATAFORMA;
        selecionar(escolhida);
        var em = central ? emPlataforma : emTenant;
        var tx = central ? txPlataforma : txTenant;
        var dados = prepararEmissao(em);
        when(sessoes.criarSessaoExterna(dados.usuario(), dados.vinculo(), "jti", null, null))
                .thenReturn("refresh-sintetico");

        var resultado = service.autenticar(CREDENCIAL, null, null);

        var ordem = inOrder(validador, tx, vinculos, em, tokens, sessoes);
        ordem.verify(validador).validar(CREDENCIAL);
        ordem.verify(tx).getTransaction(any(TransactionDefinition.class));
        ordem.verify(vinculos).buscarAtivoParaEmissao(ISSUER, SUBJECT);
        ordem.verify(em).find(UsuarioModel.class, 7L);
        ordem.verify(em).refresh(dados.usuario(), LockModeType.PESSIMISTIC_WRITE);
        ordem.verify(tokens).gerarTokenComJti(dados.usuario());
        ordem.verify(sessoes).criarSessaoExterna(dados.usuario(), dados.vinculo(), "jti", null, null);
        ordem.verify(tx).commit(any());
        assertThat(resultado.token()).isEqualTo("jwt-sintetico");
        assertThat(resultado.refreshToken()).isEqualTo("refresh-sintetico");
        verifyNoInteractions(central ? emTenant : emPlataforma, central ? txTenant : txPlataforma);
    }

    @ParameterizedTest
    @EnumSource(Origem.class)
    void vinculaRevogacaoWebNaTransacaoExterna(Origem origem) {
        boolean central = origem == Origem.PLATAFORMA;
        selecionar(origem);
        var em = central ? emPlataforma : emTenant;
        var tx = central ? txPlataforma : txTenant;
        var dados = prepararEmissao(em);
        byte[] hash = new byte[32];
        when(sessoes.criarSessaoExterna(dados.usuario(), dados.vinculo(), "jti", null, null, null, hash))
                .thenReturn("renovacao");
        var resposta = service.autenticar(CREDENCIAL, null, null, hash);
        var ordem = inOrder(sessoes, tx);
        ordem.verify(sessoes).criarSessaoExterna(dados.usuario(), dados.vinculo(), "jti", null, null, null, hash);
        ordem.verify(tx).commit(any());
        assertThat(resposta.refreshToken()).isEqualTo("renovacao");
        verifyNoInteractions(central ? emTenant : emPlataforma, central ? txTenant : txPlataforma);
    }

    @Test
    void rejeitaCredencialSemAbrirTransacao() {
        selecionar(Origem.PLATAFORMA);
        when(validador.validar(CREDENCIAL)).thenThrow(new SsoAuthenticationException("Credencial invalida."));

        assertThatThrownBy(() -> service.autenticar(CREDENCIAL, null, null))
                .isInstanceOf(SsoAuthenticationException.class);
        verifyNoInteractions(txPlataforma, txTenant, vinculos, emPlataforma, emTenant, sessoes, tokens);
    }

    @Test
    void rejeitaQuandoConsultaDeVinculoAtivoNaoEncontraRegistro() {
        selecionar(Origem.TENANT);
        prepararCredencial();
        // Ausência e revogação têm a mesma resposta: a consulta aceita só vínculos ativos.
        when(vinculos.buscarAtivoParaEmissao(ISSUER, SUBJECT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.autenticar(CREDENCIAL, null, null))
                .isInstanceOf(SsoAuthenticationException.class)
                .hasMessage("Identidade externa nao autorizada.");
        verify(txTenant).rollback(any());
        verify(sessoes).capturarGeracaoDeAutenticacao();
        verifyNoInteractions(emTenant, emPlataforma, txPlataforma, tokens);
    }

    @Test
    void rejeitaUsuarioQueEstaInativoNaReleituraSobBloqueio() {
        selecionar(Origem.TENANT);
        var dados = prepararEmissao(emTenant);
        doAnswer(invocacao -> {
            ReflectionTestUtils.setField(dados.usuario(), "status", StatusEnum.INATIVO);
            return null;
        }).when(emTenant).refresh(dados.usuario(), LockModeType.PESSIMISTIC_WRITE);

        assertThatThrownBy(() -> service.autenticar(CREDENCIAL, null, null))
                .isInstanceOf(SsoAuthenticationException.class);
        verify(txTenant).rollback(any());
        verify(sessoes).capturarGeracaoDeAutenticacao();
        verifyNoInteractions(tokens, emPlataforma, txPlataforma);
    }

    @Test
    void propagaFalhaDeGravacaoESolicitaRollback() {
        selecionar(Origem.TENANT);
        var dados = prepararEmissao(emTenant);
        var falha = new IllegalStateException("falha de gravação simulada");
        when(sessoes.criarSessaoExterna(dados.usuario(), dados.vinculo(), "jti", null, null))
                .thenThrow(falha);

        assertThatThrownBy(() -> service.autenticar(CREDENCIAL, null, null)).isSameAs(falha);
        verify(txTenant).rollback(any());
        verify(txTenant, never()).commit(any());
        verifyNoInteractions(emPlataforma, txPlataforma);
    }

    @Test
    void falhaDeCommitImpedeRetornoMesmoDepoisDaGravacao() {
        selecionar(Origem.PLATAFORMA);
        var dados = prepararEmissao(emPlataforma);
        when(sessoes.criarSessaoExterna(dados.usuario(), dados.vinculo(), "jti", null, null))
                .thenReturn("refresh-sintetico");
        var falha = new TransactionSystemException("falha de commit simulada");
        doThrow(falha).when(txPlataforma).commit(any());

        assertThatThrownBy(() -> service.autenticar(CREDENCIAL, null, null)).isSameAs(falha);
        var ordem = inOrder(sessoes, txPlataforma);
        ordem.verify(sessoes).criarSessaoExterna(dados.usuario(), dados.vinculo(), "jti", null, null);
        ordem.verify(txPlataforma).commit(any());
        verifyNoInteractions(emTenant, txTenant);
    }

    private void selecionar(Origem selecionada) {
        if (selecionada == Origem.PLATAFORMA) {
            origem.definirPlataforma();
        } else {
            tenant.definir(9L);
            origem.definirTenant();
        }
    }

    private void prepararCredencial() {
        when(validador.validar(CREDENCIAL)).thenReturn(new IdentidadeExternaVerificada(ISSUER, SUBJECT));
    }

    private Dados prepararEmissao(EntityManager em) {
        prepararCredencial();
        var usuario = new UsuarioModel(new UsuarioRecord("usuario@teste.com", "Senha@123"), "hash");
        ReflectionTestUtils.setField(usuario, "id", 7L);
        var vinculo = new UsuarioIdentidadeExternaModel(7L, ISSUER, SUBJECT, 7L, Instant.now());
        ReflectionTestUtils.setField(vinculo, "id", 12L);
        when(vinculos.buscarAtivoParaEmissao(ISSUER, SUBJECT)).thenReturn(Optional.of(vinculo));
        when(em.find(UsuarioModel.class, 7L)).thenReturn(usuario);
        when(tokens.gerarTokenComJti(usuario)).thenReturn(new TokenGeradoSecurity("jwt-sintetico", "jti"));
        return new Dados(usuario, vinculo);
    }

    private record Dados(UsuarioModel usuario, UsuarioIdentidadeExternaModel vinculo) {
    }
}
