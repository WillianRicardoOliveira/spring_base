package com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;
import com.empresa.erp.domain.acesso.usuarioSessao.model.UsuarioSessaoModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

class RevogacaoIdentidadeExternaServiceTest {

    private final EntityManager emPlataforma = mock(EntityManager.class);
    private final EntityManager emTenant = mock(EntityManager.class);
    private final PlatformTransactionManager txPlataforma = mock(PlatformTransactionManager.class);
    private final PlatformTransactionManager txTenant = mock(PlatformTransactionManager.class);
    private final UsuarioLogadoService usuarioLogado = mock(UsuarioLogadoService.class);
    private final ContextoTenant tenant = new ContextoTenant();
    private final ContextoOrigemPersistencia origem = new ContextoOrigemPersistencia(tenant);
    private final RevogacaoIdentidadeExternaService service = new RevogacaoIdentidadeExternaService(
            origem, usuarioLogado, txPlataforma, txTenant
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
    void revogaSomenteSessoesSelecionadasDoVinculoDoTitular(Origem origemEscolhida) {
        selecionar(origemEscolhida);
        boolean central = origemEscolhida == Origem.PLATAFORMA;
        var em = central ? emPlataforma : emTenant;
        var tx = central ? txPlataforma : txTenant;
        var usuario = usuarioAtivo();
        var vinculo = vinculo(12L, "sub");
        var outro = vinculo(13L, "outro-sub");
        var sessao = sessaoExterna(usuario, vinculo);
        var sessaoOutroVinculo = sessaoExterna(usuario, outro);
        var sessaoSenha = new UsuarioSessaoModel(usuario, "hash-local", "jti-local",
                LocalDateTime.now().plusDays(1), null, null);
        var buscaVinculo = buscarVinculo(em, vinculo);
        var buscaSessoes = buscarSessoes(em);
        when(buscaSessoes.getResultList()).thenReturn(List.of(sessao));
        when(usuarioLogado.getId()).thenReturn(7L);
        when(em.find(UsuarioModel.class, 7L)).thenReturn(usuario);

        service.revogarProprioVinculo(12L);

        verify(buscaVinculo).setParameter("ator", 7L);
        verify(buscaSessoes).setParameter("vinculo", 12L);
        verify(buscaSessoes).setParameter("ator", 7L);
        verify(buscaSessoes).setParameter("ativo", StatusEnum.ATIVO);
        assertThat(vinculo.estaAtivo()).isFalse();
        assertThat(vinculo.getRevogadoPor()).isEqualTo(7L);
        assertThat(vinculo.getRevogadoEm()).isAfterOrEqualTo(vinculo.getCriadoEm());
        assertThat(vinculo.getMotivoRevogacao()).isEqualTo("VINCULO_EXTERNO_REVOGADO_PELO_TITULAR");
        assertThat(sessao.estaAtiva()).isFalse();
        assertThat(sessao.getRevogadoPor()).isEqualTo(7L);
        assertThat(sessaoOutroVinculo.estaAtiva()).isTrue();
        assertThat(sessaoSenha.estaAtiva()).isTrue();
        verify(em, never()).remove(any());
        verify(tx).commit(any());
        verifyNoInteractions(central ? emTenant : emPlataforma, central ? txTenant : txPlataforma);
    }

    @Test
    void rejeitaOperacaoSemAtorAutenticadoAntesDaTransacao() {
        selecionar(Origem.PLATAFORMA);
        when(usuarioLogado.getId()).thenThrow(new ValidacaoException("Usuario nao autenticado."));

        assertThatThrownBy(() -> service.revogarProprioVinculo(12L))
                .isInstanceOf(ValidacaoException.class);
        verifyNoInteractions(emPlataforma, emTenant, txPlataforma, txTenant);
    }

    @Test
    void rejeitaVinculoQueNaoPertenceAoTitular() {
        selecionar(Origem.TENANT);
        var busca = buscarVinculo(emTenant, null);
        when(usuarioLogado.getId()).thenReturn(8L);

        assertThatThrownBy(() -> service.revogarProprioVinculo(12L))
                .isInstanceOf(AccessDeniedException.class);
        verify(busca).setParameter("ator", 8L);
        verify(emTenant, never()).createQuery(any(String.class), eq(UsuarioSessaoModel.class));
        verify(txTenant).rollback(any());
    }

    @Test
    void preservaAuditoriaQuandoVinculoJaFoiRevogado() {
        selecionar(Origem.PLATAFORMA);
        var vinculo = vinculo(12L, "sub");
        vinculo.revogar(7L, "MOTIVO_ORIGINAL", Instant.now());
        var data = vinculo.getRevogadoEm();
        buscarVinculo(emPlataforma, vinculo);
        when(usuarioLogado.getId()).thenReturn(7L);
        when(emPlataforma.find(UsuarioModel.class, 7L)).thenReturn(usuarioAtivo());

        service.revogarProprioVinculo(12L);

        assertThat(vinculo.getRevogadoEm()).isEqualTo(data);
        assertThat(vinculo.getMotivoRevogacao()).isEqualTo("MOTIVO_ORIGINAL");
        verify(emPlataforma, never()).createQuery(any(String.class), eq(UsuarioSessaoModel.class));
        verify(emPlataforma, never()).remove(any());
    }

    @Test
    void solicitaRollbackSeFalharAoBloquearSessoes() {
        selecionar(Origem.TENANT);
        var vinculo = vinculo(12L, "sub");
        buscarVinculo(emTenant, vinculo);
        var sessoes = buscarSessoes(emTenant);
        when(sessoes.getResultList()).thenThrow(new PessimisticLockingFailureException("falha simulada"));
        when(usuarioLogado.getId()).thenReturn(7L);
        when(emTenant.find(UsuarioModel.class, 7L)).thenReturn(usuarioAtivo());

        assertThatThrownBy(() -> service.revogarProprioVinculo(12L))
                .isInstanceOf(PessimisticLockingFailureException.class);
        assertThat(vinculo.estaAtivo()).isTrue();
        verify(txTenant).rollback(any());
        verify(txTenant, never()).commit(any());
        verifyNoInteractions(emPlataforma, txPlataforma);
    }

    private void selecionar(Origem escolhida) {
        if (escolhida == Origem.PLATAFORMA) {
            origem.definirPlataforma();
        } else {
            tenant.definir(9L);
            origem.definirTenant();
        }
    }

    @SuppressWarnings("unchecked")
    private static TypedQuery<UsuarioIdentidadeExternaModel> buscarVinculo(
            EntityManager em, UsuarioIdentidadeExternaModel vinculo
    ) {
        TypedQuery<UsuarioIdentidadeExternaModel> busca = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(contains("vinculo.idUsuario = :ator"), eq(UsuarioIdentidadeExternaModel.class)))
                .thenReturn(busca);
        when(busca.getSingleResultOrNull()).thenReturn(vinculo);
        return busca;
    }

    @SuppressWarnings("unchecked")
    private static TypedQuery<UsuarioSessaoModel> buscarSessoes(EntityManager em) {
        TypedQuery<UsuarioSessaoModel> busca = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(contains("sessao.idVinculoExterno = :vinculo"), eq(UsuarioSessaoModel.class)))
                .thenReturn(busca);
        return busca;
    }

    private static UsuarioIdentidadeExternaModel vinculo(long id, String sub) {
        var vinculo = new UsuarioIdentidadeExternaModel(7L, "https://idp.teste", sub, 7L, Instant.now());
        ReflectionTestUtils.setField(vinculo, "id", id);
        return vinculo;
    }

    private static UsuarioModel usuarioAtivo() {
        var usuario = new UsuarioModel(new UsuarioRecord("usuario@teste.com", "Senha@123"), "hash");
        ReflectionTestUtils.setField(usuario, "id", 7L);
        return usuario;
    }

    private static UsuarioSessaoModel sessaoExterna(UsuarioModel usuario, UsuarioIdentidadeExternaModel vinculo) {
        return UsuarioSessaoModel.criarComIdentidadeExterna(usuario, vinculo, "hash", "jti",
                LocalDateTime.now().plusDays(1), null, null);
    }
}
