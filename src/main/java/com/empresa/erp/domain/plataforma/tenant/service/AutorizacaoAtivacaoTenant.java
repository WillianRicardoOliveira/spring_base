package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;

@Component
final class AutorizacaoAtivacaoTenant {

    private static final String AUTORIDADE =
            com.empresa.erp.domain.plataforma.tenant.repository.AtivacaoTenantPlataformaRepository.AUTORIDADE;
    private final ContextoOrigemPersistencia origem;

    AutorizacaoAtivacaoTenant(ContextoOrigemPersistencia origem) {
        this.origem = origem;
    }

    long exigirSolicitante() {
        var autenticacao = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacao == null || !autenticacao.isAuthenticated()
                || !(autenticacao.getPrincipal() instanceof UsuarioAutenticado usuario)
                || usuario.getId() == null || usuario.getId() <= 0 || !usuario.isEnabled()
                || origem.getOrigem() != Origem.PLATAFORMA
                || autenticacao.getAuthorities().stream().noneMatch(a -> AUTORIDADE.equals(a.getAuthority()))) {
            throw new AccessDeniedException("Solicitante nao autorizado para ativacao.");
        }
        return usuario.getId();
    }
}
