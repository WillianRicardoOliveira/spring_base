package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;

import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

class OperacoesAdministrativasTenantTest {

    @Test
    void tenantNaoPodeSuspenderNemAtribuirAutoridades() {
        var tenant = new ContextoTenant();
        tenant.definir(41L);
        var origem = new ContextoOrigemPersistencia(tenant);
        origem.definirTenant();
        verificarRejeicao(origem);
    }

    @Test
    void origemPlataformaSemOperadorLocalNaoPodeExecutarComandos() {
        var origem = new ContextoOrigemPersistencia(new ContextoTenant());
        origem.definirPlataforma();
        verificarRejeicao(origem);
    }

    @Test
    void associaPerfilDeListagemComAuditoriaParaOutroOperador() {
        var origem = new ContextoOrigemPersistencia(new ContextoTenant());
        origem.definirPlataforma();
        var central = mock(EntityManager.class);
        var auditoria = mock(AuditoriaAutoridadesTenant.class);
        var associacao = new AssociacaoOperadorTenantService(origem, auditoria);
        ReflectionTestUtils.setField(associacao, "central", central);

        var autorizarAtor = mock(Query.class, RETURNS_SELF);
        var bloquearUsuario = mock(Query.class, RETURNS_SELF);
        var bloquearPerfil = mock(Query.class, RETURNS_SELF);
        var consultarVinculo = mock(Query.class, RETURNS_SELF);
        var consultarPermissoes = mock(Query.class, RETURNS_SELF);
        var consultarConflitos = mock(Query.class, RETURNS_SELF);
        var inserirVinculo = mock(Query.class, RETURNS_SELF);
        when(central.createNativeQuery(contains("WHERE usuario.id = :ator"))).thenReturn(autorizarAtor);
        when(central.createNativeQuery(contains("SELECT id FROM usuario WHERE"))).thenReturn(bloquearUsuario);
        when(central.createNativeQuery(contains("SELECT id FROM perfil_plataforma"))).thenReturn(bloquearPerfil);
        when(central.createNativeQuery(contains("SELECT vinculo.status"))).thenReturn(consultarVinculo);
        when(central.createNativeQuery(contains("SELECT permissao.chave"))).thenReturn(consultarPermissoes);
        when(central.createNativeQuery(contains("SELECT vinculo.id"))).thenReturn(consultarConflitos);
        when(central.createNativeQuery(contains("INSERT INTO usuario_perfil_plataforma"))).thenReturn(inserirVinculo);
        when(autorizarAtor.getResultList()).thenReturn(List.of(2L));
        when(bloquearUsuario.getSingleResultOrNull()).thenReturn(3L);
        when(bloquearPerfil.getSingleResultOrNull()).thenReturn(15L);
        when(consultarPermissoes.getResultList()).thenReturn(List.<Object[]>of(
                new Object[]{"PLATAFORMA_TENANT_LISTAR", 0, true, "PLATAFORMA", 0, 15L}));
        when(consultarConflitos.getResultList()).thenReturn(List.of());
        when(inserirVinculo.executeUpdate()).thenReturn(1);

        var ator = mock(UsuarioAutenticado.class);
        when(ator.getId()).thenReturn(2L);
        when(ator.isEnabled()).thenReturn(true);
        var anterior = SecurityContextHolder.getContext();
        var teste = SecurityContextHolder.createEmptyContext();
        teste.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                ator, null, AuthorityUtils.createAuthorityList(AtribuicaoAutoridadeTenantService.AUTORIDADE)));
        try {
            SecurityContextHolder.setContext(teste);

            assertEquals(AssociacaoOperadorTenantService.Resultado.ASSOCIADO, associacao.associar(15L, 3L));
            verify(inserirVinculo).setParameter("usuario", 3L);
            verify(inserirVinculo).setParameter("perfil", 15L);
            verify(auditoria).associacao(central, 15L, 3L, 2L);
        } finally {
            SecurityContextHolder.setContext(anterior);
        }
    }

    @Test
    void operadorDeListagemNaoPodeAtivarTenant() {
        var origem = new ContextoOrigemPersistencia(new ContextoTenant());
        origem.definirPlataforma();
        var autorizacao = new AutorizacaoAtivacaoTenant(origem);
        var ator = mock(UsuarioAutenticado.class);
        when(ator.getId()).thenReturn(2L);
        when(ator.isEnabled()).thenReturn(true);

        var anterior = SecurityContextHolder.getContext();
        var teste = SecurityContextHolder.createEmptyContext();
        teste.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                ator, null, AuthorityUtils.createAuthorityList("PLATAFORMA_TENANT_LISTAR")));
        try {
            SecurityContextHolder.setContext(teste);

            assertThrows(AccessDeniedException.class, autorizacao::exigirSolicitante);
        } finally {
            SecurityContextHolder.setContext(anterior);
        }
    }

    private static void verificarRejeicao(ContextoOrigemPersistencia origem) {
        EntityManager central = mock(EntityManager.class);
        ApplicationEventPublisher eventos = mock(ApplicationEventPublisher.class);
        var suspensao = new SuspensaoTenantService(origem, eventos, mock(AuditoriaSuspensaoTenant.class));
        var atribuicao = new AtribuicaoAutoridadeTenantService(origem, mock(AuditoriaAutoridadesTenant.class));
        var associacao = new AssociacaoOperadorTenantService(origem, mock(AuditoriaAutoridadesTenant.class));
        ReflectionTestUtils.setField(suspensao, "central", central);
        ReflectionTestUtils.setField(atribuicao, "central", central);
        ReflectionTestUtils.setField(associacao, "central", central);
        SecurityContext anterior = SecurityContextHolder.getContext();
        try {
            SecurityContext teste = SecurityContextHolder.createEmptyContext();
            teste.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    "identidade-sem-usuario-local", null, AuthorityUtils.createAuthorityList(
                            SuspensaoTenantService.AUTORIDADE, AtribuicaoAutoridadeTenantService.AUTORIDADE)));
            SecurityContextHolder.setContext(teste);
            assertThrows(AccessDeniedException.class, () -> suspensao.suspender(41));
            assertThrows(AccessDeniedException.class,
                    () -> atribuicao.atribuir(15, AtribuicaoAutoridadeTenantService.AutoridadeOperacional.PROVISIONAR));
            assertThrows(AccessDeniedException.class, () -> associacao.associar(15, 16));
            verifyNoInteractions(central, eventos);
        } finally {
            SecurityContextHolder.setContext(anterior);
        }
    }
}
