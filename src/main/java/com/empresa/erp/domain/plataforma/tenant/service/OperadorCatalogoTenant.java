package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;

import jakarta.persistence.EntityManager;

final class OperadorCatalogoTenant {

    private OperadorCatalogoTenant() {
    }

    static long exigir(ContextoOrigemPersistencia origem, EntityManager central, String autoridade) {
        var autenticacao = SecurityContextHolder.getContext().getAuthentication();
        if (origem.getOrigem() != Origem.PLATAFORMA || autenticacao == null || !autenticacao.isAuthenticated()
                || !(autenticacao.getPrincipal() instanceof UsuarioAutenticado usuario)
                || usuario.getId() == null || usuario.getId() <= 0 || !usuario.isEnabled()
                || autenticacao.getAuthorities().stream().noneMatch(a -> autoridade.equals(a.getAuthority()))) {
            throw new AccessDeniedException("Operador nao autorizado.");
        }
        if (central.createNativeQuery("""
                SELECT usuario.id FROM usuario
                JOIN usuario_perfil_plataforma membro ON membro.id_usuario = usuario.id AND membro.status = 0
                JOIN perfil_plataforma perfil ON perfil.id = membro.id_perfil_plataforma AND perfil.status = 0
                JOIN perfil_plataforma_permissao acesso ON acesso.id_perfil_plataforma = perfil.id AND acesso.status = 0
                JOIN permissao ON permissao.id = acesso.id_permissao AND permissao.status = 0
                    AND permissao.escopo = 'PLATAFORMA' AND permissao.sistema = TRUE
                WHERE usuario.id = :ator AND usuario.status = 0
                  AND CAST(permissao.chave AS BINARY) = CAST(:autoridade AS BINARY)
                FOR SHARE
                """).setParameter("ator", usuario.getId()).setParameter("autoridade", autoridade)
                .getResultList().isEmpty()) {
            throw new AccessDeniedException("Operador nao autorizado.");
        }
        return usuario.getId();
    }

    static long exigirAuditorSegregado(ContextoOrigemPersistencia origem, EntityManager central) {
        long ator = exigir(origem, central, AutorizacaoConsultaAuditoriaTenant.CONSULTAR);
        exigirSegregacaoAuditor(central, ator);
        return ator;
    }

    static void exigirSegregacaoAuditor(EntityManager central, long ator) {
        var autoridades = central.createNativeQuery("""
                SELECT p.chave FROM usuario_perfil_plataforma m
                JOIN usuario u ON u.id = m.id_usuario AND u.status = 0
                JOIN perfil_plataforma f ON f.id = m.id_perfil_plataforma
                JOIN perfil_plataforma_permissao a ON a.id_perfil_plataforma = f.id
                JOIN permissao p ON p.id = a.id_permissao
                WHERE m.id_usuario = :ator AND m.status = 0 AND f.status = 0
                  AND a.status = 0 AND p.status = 0 AND p.escopo = 'PLATAFORMA'
                FOR SHARE
                """).setParameter("ator", ator).getResultList();
        if (!autoridades.contains(AutorizacaoConsultaAuditoriaTenant.CONSULTAR)) {
            throw new AccessDeniedException("Operador nao autorizado.");
        }
        for (Object valor : autoridades) {
            String chave = (String) valor;
            if (chave.startsWith("PLATAFORMA_TENANT_")
                    || AtribuicaoAutoridadeTenantService.AutoridadeOperacional.aceitaChave(chave)
                    || AutorizacaoConsultaAuditoriaTenant.GERIR_ESCOPO.equals(chave)
                    || chave.startsWith("PLATAFORMA_AUDITORIA_PRESERVACAO_")) {
                throw new AccessDeniedException("Operador nao autorizado.");
            }
        }
    }
}

