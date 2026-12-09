package com.empresa.erp.domain.plataforma.tenant.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Campo;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Consulta;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Trilha;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/** Leitura interna da projeção suportada da trilha de manutenção, sem endpoint. */
@Repository
class LeituraAuditoriaManutencaoMySql {
    private static final Set<Campo> CAMPOS = Set.of(Campo.OCORRIDO_EM, Campo.EVENTO, Campo.ATOR_ID);

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    static boolean aceita(Consulta consulta, Cursor cursor) {
        return consulta != null && consulta.trilha() == Trilha.MANUTENCAO && CAMPOS.containsAll(consulta.campos())
                && (cursor == null || (cursor.id() > 0 && cursor.ocorridoEm() != null
                        && cursor.ocorridoEm().getNano() % 1000 == 0
                        && !cursor.ocorridoEm().isBefore(consulta.inicio()) && cursor.ocorridoEm().isBefore(consulta.fim())));
    }

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true, timeout = 5)
    List<Linha> ler(Consulta consulta, Cursor cursor) {
        if (!aceita(consulta, cursor)) {
            return null;
        }
        var campos = consulta.campos();
        var sql = central.createNativeQuery("""
                SELECT IF(:data, e.ocorrido_em, NULL), IF(:evento, e.evento, NULL), IF(:ator, e.ator_id, NULL),
                       e.ocorrido_em, e.id
                FROM tenant_manutencao_evento e JOIN tenant_manutencao_operacao o ON o.id = e.operacao_id
                WHERE o.tenant_id = :tenant AND e.ocorrido_em >= :inicio AND e.ocorrido_em < :fim
                  AND (e.ocorrido_em > :cursorEm OR (e.ocorrido_em = :cursorEm AND e.id > :cursorId))
                ORDER BY e.ocorrido_em, e.id
                """).setParameter("data", campos.contains(Campo.OCORRIDO_EM))
                .setParameter("evento", campos.contains(Campo.EVENTO))
                .setParameter("ator", campos.contains(Campo.ATOR_ID))
                .setParameter("tenant", consulta.tenant()).setParameter("inicio", utc(consulta.inicio()))
                .setParameter("fim", utc(consulta.fim()))
                .setParameter("cursorEm", utc(cursor == null ? consulta.inicio() : cursor.ocorridoEm()))
                .setParameter("cursorId", cursor == null ? 0L : cursor.id()).setMaxResults(consulta.limite());
        List<?> linhas = sql.getResultList();
        return linhas.stream().map(linha -> {
            var valores = (Object[]) linha;
            return new Linha(instante(valores[0]), (String) valores[1],
                    valores[2] == null ? null : ((Number) valores[2]).longValue(),
                    new Cursor(instante(valores[3]), ((Number) valores[4]).longValue()));
        }).toList();
    }

    private static LocalDateTime utc(Instant valor) {
        return LocalDateTime.ofInstant(valor, ZoneOffset.UTC);
    }

    private static Instant instante(Object valor) {
        if (valor instanceof java.sql.Timestamp timestamp) {
            valor = timestamp.toLocalDateTime();
        }
        return valor == null ? null : ((LocalDateTime) valor).toInstant(ZoneOffset.UTC);
    }

    record Cursor(Instant ocorridoEm, long id) {}
    record Linha(Instant ocorridoEm, String evento, Long ator, Cursor cursorInterno) {}
}
