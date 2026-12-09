package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class SuspensaoTenantService {

    public static final String AUTORIDADE = "PLATAFORMA_TENANT_SUSPENDER";

    private final ContextoOrigemPersistencia origem;
    private final ApplicationEventPublisher eventos;
    private final AuditoriaSuspensaoTenant auditoria;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public SuspensaoTenantService(ContextoOrigemPersistencia origem, ApplicationEventPublisher eventos,
            AuditoriaSuspensaoTenant auditoria) {
        this.origem = origem;
        this.eventos = eventos;
        this.auditoria = auditoria;
    }

    @Transactional(transactionManager = "plataformaTransactionManager")
    public Resultado suspender(long tenantId) {
        long ator = exigirOperador();
        if (tenantId <= 0) {
            return Resultado.INELEGIVEL;
        }
        Object estado = central.createNativeQuery("""
                SELECT estado_ciclo_vida FROM tenant WHERE id = :tenant FOR UPDATE
                """).setParameter("tenant", tenantId).getSingleResultOrNull();
        if ("SUSPENSO".equals(estado)) {
            return Resultado.JA_SUSPENSO;
        }
        if (!"ATIVO".equals(estado)) {
            return Resultado.INELEGIVEL;
        }

        int alteradas = central.createNativeQuery("""
                UPDATE tenant SET estado_ciclo_vida = 'SUSPENSO', acesso_habilitado = FALSE
                WHERE id = :tenant AND estado_ciclo_vida = 'ATIVO' AND acesso_habilitado = TRUE
                  AND EXISTS (SELECT 1 FROM tenant_ativacao ativacao WHERE ativacao.tenant_id = :tenant)
                """).setParameter("tenant", tenantId).executeUpdate();
        if (alteradas == 0) {
            return Resultado.INELEGIVEL;
        }
        if (alteradas != 1) {
            throw new IllegalStateException("Suspensao alterou mais de um tenant.");
        }
        return registrarBloqueio(tenantId, ator);
    }

    @Transactional(transactionManager = "plataformaTransactionManager", timeout = 5)
    public Resultado conterEmergencialmente(long tenantId, long revisaoEsperada) {
        long ator = exigirOperador();
        if (tenantId <= 0 || revisaoEsperada <= 0) {
            return Resultado.INELEGIVEL;
        }
        Object estado = central.createNativeQuery("""
                SELECT estado_ciclo_vida FROM tenant
                WHERE id = :tenant AND revisao_catalogo = :revisao FOR UPDATE
                """).setParameter("tenant", tenantId).setParameter("revisao", revisaoEsperada).getSingleResultOrNull();
        if (!"ATIVO".equals(estado) && !"SUSPENSO".equals(estado)) {
            return Resultado.INELEGIVEL;
        }
        int linhas = central.createNativeQuery("""
                UPDATE tenant SET estado_ciclo_vida = 'SUSPENSO', acesso_habilitado = FALSE
                WHERE id = :tenant AND revisao_catalogo = :revisao
                  AND EXISTS (SELECT 1 FROM tenant_ativacao a WHERE a.tenant_id = :tenant)
                """).setParameter("tenant", tenantId).setParameter("revisao", revisaoEsperada).executeUpdate();
        if (linhas == 0) {
            return Resultado.INELEGIVEL;
        }
        if (linhas != 1) {
            throw new IllegalStateException("Contencao emergencial ambigua.");
        }
        return registrarBloqueio(tenantId, ator);
    }

    private Resultado registrarBloqueio(long tenantId, long ator) {
        auditoria.registrar(tenantId, ator);
        if (central.createNativeQuery("""
                INSERT INTO tenant_revogacao_suspensao (tenant_id, revisao_catalogo)
                SELECT id, revisao_catalogo FROM tenant WHERE id = :tenant
                """).setParameter("tenant", tenantId).executeUpdate() != 1) {
            throw new IllegalStateException("Nao foi possivel registrar a revogacao pendente.");
        }
        long revisao = ((Number) central.createNativeQuery("SELECT revisao_catalogo FROM tenant WHERE id = :tenant")
                .setParameter("tenant", tenantId).getSingleResult()).longValue();
        eventos.publishEvent(new TenantSuspenso(tenantId, revisao));
        return Resultado.SUSPENSO;
    }

    private long exigirOperador() {
        var autenticacao = SecurityContextHolder.getContext().getAuthentication();
        if (origem.getOrigem() != Origem.PLATAFORMA || autenticacao == null || !autenticacao.isAuthenticated()
                || !(autenticacao.getPrincipal() instanceof UsuarioAutenticado usuario)
                || usuario.getId() == null || usuario.getId() <= 0 || !usuario.isEnabled()
                || autenticacao.getAuthorities().stream().noneMatch(a -> AUTORIDADE.equals(a.getAuthority()))) {
            throw new AccessDeniedException("Operador nao autorizado para suspensao.");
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
                """).setParameter("ator", usuario.getId()).setParameter("autoridade", AUTORIDADE)
                .getResultList().isEmpty()) {
            throw new AccessDeniedException("Operador nao autorizado para suspensao.");
        }
        return usuario.getId();
    }

    public record TenantSuspenso(long tenantId, long revisaoCatalogo) {
    }

    public enum Resultado {
        SUSPENSO, JA_SUSPENSO, INELEGIVEL
    }
}
