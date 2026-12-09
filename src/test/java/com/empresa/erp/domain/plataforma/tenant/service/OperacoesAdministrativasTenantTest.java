package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;

import jakarta.persistence.EntityManager;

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
