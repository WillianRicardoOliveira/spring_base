package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.plataforma.tenant.service.RegistroConsultaAuditoriaTenant.Evento;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Repository
class RegistroEscopoConsultaAuditoriaMySql {
    private final ContextoOrigemPersistencia origem;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    RegistroEscopoConsultaAuditoriaMySql(ContextoOrigemPersistencia origem) {
        this.origem = origem;
    }

    /** Consulta e revogação disputam o bloqueio do mesmo tenant antes de ler o diário. */
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    boolean vigenteSobBloqueio(Evento evento) {
        if (evento.concessao() == null || !bloquearTenant(evento.tenant(), false)
                || OperadorCatalogoTenant.exigirAuditorSegregado(origem, central) != evento.ator()) {
            return false;
        }
        byte[] concessao = bytes(evento.concessao());
        if (central.createNativeQuery("""
                SELECT id FROM tenant_auditoria_escopo_evento
                WHERE id = :id AND acao = 'CONCESSAO' AND tenant_id = :tenant AND beneficiario_id = :ator
                  AND trilha = :trilha AND finalidade = :finalidade
                  AND periodo_inicio_em <= :inicio AND periodo_fim_em >= :fim
                  AND (projecao_mascara & :mascara) = :mascara AND limite_pagina >= :limite
                FOR SHARE
                """).setParameter("id", concessao).setParameter("tenant", evento.tenant())
                .setParameter("ator", evento.ator()).setParameter("trilha", evento.trilha().name())
                .setParameter("finalidade", evento.finalidade().name())
                .setParameter("inicio", utc(evento.inicio())).setParameter("fim", utc(evento.fim()))
                .setParameter("mascara", evento.mascara()).setParameter("limite", evento.limite())
                .getSingleResultOrNull() == null || revogacao(concessao) != null) {
            return false;
        }
        return central.createNativeQuery("""
                SELECT id FROM tenant_auditoria_escopo_evento
                WHERE id = :id AND valido_ate > UTC_TIMESTAMP(6) FOR SHARE
                """).setParameter("id", concessao).getSingleResultOrNull() != null;
    }

    @Transactional(transactionManager = "plataformaTransactionManager", timeout = 5)
    boolean conceder(UUID id, AutorizacaoConsultaAuditoriaTenant.Escopo escopo, int limite) {
        if (id == null || escopo == null || limite < 1 || limite > 100 || escopo.campos().isEmpty()
                || escopo.inicio().getNano() % 1000 != 0 || escopo.fim().getNano() % 1000 != 0
                || escopo.validoAte().getNano() % 1000 != 0) {
            return false;
        }
        if (!bloquearTenant(escopo.tenant(), true)) {
            return false;
        }
        long gestor = OperadorCatalogoTenant.exigir(origem, central, AutorizacaoConsultaAuditoriaTenant.GERIR_ESCOPO);
        if (gestor == escopo.ator()) {
            return false;
        }
        OperadorCatalogoTenant.exigirSegregacaoAuditor(central, escopo.ator());
        byte[] chave = bytes(id);
        if (revogacao(chave) != null) {
            return false;
        }
        int mascara = mascara(escopo.campos());
        if (parametrosConcessao(central.createNativeQuery("""
                SELECT id FROM tenant_auditoria_escopo_evento
                WHERE id = :id AND tenant_id = :tenant AND beneficiario_id = :beneficiario AND ator_id = :ator
                  AND acao = 'CONCESSAO' AND trilha = :trilha AND finalidade = :finalidade
                  AND periodo_inicio_em = :inicio AND periodo_fim_em = :fim AND projecao_mascara = :mascara
                  AND limite_pagina = :limite AND valido_ate = :validade AND valido_ate > UTC_TIMESTAMP(6)
                FOR SHARE
                """), chave, escopo, gestor, mascara, limite).getSingleResultOrNull() != null) {
            return true;
        }
        if (central.createNativeQuery("SELECT id FROM tenant_auditoria_escopo_evento WHERE id = :id FOR SHARE")
                .setParameter("id", chave).getSingleResultOrNull() != null) {
            return false;
        }
        return parametrosConcessao(central.createNativeQuery("""
                INSERT INTO tenant_auditoria_escopo_evento
                    (id, tenant_id, beneficiario_id, ator_id, trilha, finalidade, acao,
                     periodo_inicio_em, periodo_fim_em, projecao_mascara, limite_pagina, valido_ate)
                SELECT :id, :tenant, :beneficiario, :ator, :trilha, :finalidade, 'CONCESSAO',
                       :inicio, :fim, :mascara, :limite, :validade
                WHERE :validade > UTC_TIMESTAMP(6)
                """), chave, escopo, gestor, mascara, limite).executeUpdate() == 1;
    }

    private static jakarta.persistence.Query parametrosConcessao(jakarta.persistence.Query query, byte[] id,
            AutorizacaoConsultaAuditoriaTenant.Escopo escopo, long gestor, int mascara, int limite) {
        return query.setParameter("id", id).setParameter("tenant", escopo.tenant())
                .setParameter("beneficiario", escopo.ator()).setParameter("ator", gestor)
                .setParameter("trilha", escopo.trilha().name()).setParameter("finalidade", escopo.finalidade().name())
                .setParameter("inicio", utc(escopo.inicio())).setParameter("fim", utc(escopo.fim()))
                .setParameter("mascara", mascara).setParameter("limite", limite)
                .setParameter("validade", utc(escopo.validoAte()));
    }

    private static int mascara(java.util.Set<AutorizacaoConsultaAuditoriaTenant.Campo> campos) {
        int resultado = 0;
        for (var campo : campos) {
            resultado |= switch (campo) {
                case OCORRIDO_EM -> 1;
                case EVENTO -> 2;
                case RESULTADO -> 4;
                case ATOR_ID -> 8;
                case CORRELACAO -> 16;
            };
        }
        return resultado;
    }

    @Transactional(transactionManager = "plataformaTransactionManager", timeout = 5)
    boolean revogar(UUID id, long tenant, UUID concessao) {
        if (id == null || concessao == null || id.equals(concessao) || !bloquearTenant(tenant, true)) {
            return false;
        }
        long gestor = OperadorCatalogoTenant.exigir(origem, central, AutorizacaoConsultaAuditoriaTenant.GERIR_ESCOPO);
        byte[] original = bytes(concessao);
        Number beneficiario = (Number) central.createNativeQuery("""
                SELECT beneficiario_id FROM tenant_auditoria_escopo_evento
                WHERE id = :id AND tenant_id = :tenant AND acao = 'CONCESSAO' FOR SHARE
                """).setParameter("id", original).setParameter("tenant", tenant).getSingleResultOrNull();
        if (beneficiario == null || beneficiario.longValue() == gestor) {
            return false;
        }
        Object[] anterior = revogacao(original);
        if (anterior != null) {
            return java.util.Arrays.equals((byte[]) anterior[0], bytes(id))
                    && ((Number) anterior[1]).longValue() == gestor;
        }
        return central.createNativeQuery("""
                INSERT INTO tenant_auditoria_escopo_evento
                    (id, tenant_id, beneficiario_id, ator_id, trilha, finalidade, acao, concessao_id, concessao_acao)
                SELECT :novo, tenant_id, beneficiario_id, :gestor, trilha, finalidade, 'REVOGACAO', id, 'CONCESSAO'
                FROM tenant_auditoria_escopo_evento WHERE id = :original AND tenant_id = :tenant
                """).setParameter("novo", bytes(id)).setParameter("gestor", gestor)
                .setParameter("original", original).setParameter("tenant", tenant).executeUpdate() == 1;
    }

    private Object[] revogacao(byte[] concessao) {
        return (Object[]) central.createNativeQuery("""
                SELECT id, ator_id FROM tenant_auditoria_escopo_evento
                WHERE concessao_id = :original AND acao = 'REVOGACAO' FOR SHARE
                """).setParameter("original", concessao).getSingleResultOrNull();
    }

    private boolean bloquearTenant(long tenant, boolean exclusivo) {
        return tenant > 0 && central.createNativeQuery("SELECT id FROM tenant WHERE id = :tenant"
                + (exclusivo ? " FOR UPDATE" : " FOR SHARE"))
                .setParameter("tenant", tenant).getSingleResultOrNull() != null;
    }

    static byte[] bytes(UUID id) {
        return id == null ? null : ByteBuffer.allocate(16)
                .putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    private static LocalDateTime utc(Instant instante) {
        return LocalDateTime.ofInstant(instante, ZoneOffset.UTC);
    }

    /** Fonte independente e autorizada da continuidade das revogações após restauração. */
    interface TestemunhoRevogacoes {
        boolean confirmarContinuidade(long tenant, UUID concessao);
    }
}
