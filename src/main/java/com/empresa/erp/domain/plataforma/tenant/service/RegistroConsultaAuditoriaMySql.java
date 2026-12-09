package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.domain.plataforma.tenant.service.RegistroConsultaAuditoriaTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.RegistroConsultaAuditoriaTenant.Resultado;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/** Persiste a evidência central. A confirmação da transação precede o retorno ao chamador. */
@Repository
class RegistroConsultaAuditoriaMySql implements RegistroConsultaAuditoriaTenant.DestinoDuravel {
    private static final String ESCOPO = """
            correlacao_id = :correlacao AND ator_id <=> :ator AND tenant_id <=> :tenant
            AND trilha <=> :trilha AND finalidade <=> :finalidade
            AND periodo_inicio_em <=> :inicio AND periodo_fim_em <=> :fim
            AND projecao_mascara <=> :mascara AND limite_pagina <=> :limite AND concessao_id <=> :concessao
            """;

    private final ContextoOrigemPersistencia origem;
    private final TransactionTemplate transacao;
    private final RegistroEscopoConsultaAuditoriaMySql escopos;
    private final org.springframework.beans.factory.ObjectProvider<RegistroEscopoConsultaAuditoriaMySql.TestemunhoRevogacoes>
            testemunhos;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    RegistroConsultaAuditoriaMySql(ContextoOrigemPersistencia origem, RegistroEscopoConsultaAuditoriaMySql escopos,
            org.springframework.beans.factory.ObjectProvider<RegistroEscopoConsultaAuditoriaMySql.TestemunhoRevogacoes> testemunhos,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager gerenciador) {
        this.origem = origem;
        this.escopos = escopos;
        this.testemunhos = testemunhos;
        this.transacao = new TransactionTemplate(gerenciador);
        this.transacao.setTimeout(5);
    }

    @Override
    public boolean registrar(Evento evento) {
        if (evento == null || TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isActualTransactionActive()) {
            return false;
        }
        try {
            boolean plataforma = origem.getOrigem() == Origem.PLATAFORMA;
            if (!plataforma && (evento.resultado() != Resultado.NEGADA || evento.ator() != null)) {
                return false;
            }
            boolean consultar = evento.resultado() != Resultado.NEGADA;
            long prazo = System.nanoTime() + java.time.Duration.ofSeconds(5).toNanos();
            if (consultar) {
                if (!Boolean.TRUE.equals(transacao.execute(status -> escopos.vigenteSobBloqueio(evento)))
                        || prazo - System.nanoTime() <= 0) {
                    return false;
                }
                var fontes = testemunhos.stream().limit(2).toList();
                if (evento.concessao() == null || fontes.size() != 1
                        || !fontes.get(0).confirmarContinuidade(evento.tenant(), evento.concessao())) {
                    return false;
                }
            }
            return Boolean.TRUE.equals(transacao.execute(status ->
                    (!consultar || (prazo - System.nanoTime() > 0 && escopos.vigenteSobBloqueio(evento)
                            && prazo - System.nanoTime() > 0))
                    && gravar(evento)));
        } catch (RuntimeException falha) {
            // Inclui commit indeterminado. A barreira não disponibiliza os dados.
            return false;
        }
    }

    private boolean gravar(Evento evento) {
        boolean resposta = evento.resultado() == Resultado.RESPOSTA_PREPARADA;
        String fase = resposta ? "RESPOSTA" : "DECISAO";
        if (escopo(central.createNativeQuery("SELECT id FROM tenant_auditoria_consulta_evento WHERE " + ESCOPO
                + " AND id = :id AND fase = :fase AND resultado = :resultado"), evento)
                .setParameter("id", bytes(evento.id())).setParameter("fase", fase)
                .setParameter("resultado", evento.resultado().name()).getSingleResultOrNull() != null) {
            return true;
        }
        if (resposta && escopo(central.createNativeQuery("SELECT id FROM tenant_auditoria_consulta_evento WHERE "
                + ESCOPO + " AND fase = 'DECISAO' AND resultado = 'AUTORIZADA'"), evento)
                .getSingleResultOrNull() == null) {
            return false;
        }
        return escopo(central.createNativeQuery("""
                INSERT INTO tenant_auditoria_consulta_evento
                    (id, correlacao_id, ator_id, tenant_id, trilha, finalidade, periodo_inicio_em,
                     periodo_fim_em, projecao_mascara, limite_pagina, fase, resultado, concessao_id)
                VALUES (:id, :correlacao, :ator, :tenant, :trilha, :finalidade, :inicio,
                        :fim, :mascara, :limite, :fase, :resultado, :concessao)
                """), evento).setParameter("id", bytes(evento.id())).setParameter("fase", fase)
                .setParameter("resultado", evento.resultado().name()).executeUpdate() == 1;
    }

    private static Query escopo(Query consulta, Evento evento) {
        return consulta.setParameter("correlacao", bytes(evento.correlacao())).setParameter("ator", evento.ator())
                .setParameter("tenant", evento.tenant())
                .setParameter("trilha", evento.trilha() == null ? null : evento.trilha().name())
                .setParameter("finalidade", evento.finalidade() == null ? null : evento.finalidade().name())
                .setParameter("inicio", utc(evento.inicio())).setParameter("fim", utc(evento.fim()))
                .setParameter("mascara", evento.mascara()).setParameter("limite", evento.limite())
                .setParameter("concessao", RegistroEscopoConsultaAuditoriaMySql.bytes(evento.concessao()));
    }

    private static LocalDateTime utc(Instant instante) {
        return instante == null ? null : LocalDateTime.ofInstant(instante, ZoneOffset.UTC);
    }

    private static byte[] bytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }
}
