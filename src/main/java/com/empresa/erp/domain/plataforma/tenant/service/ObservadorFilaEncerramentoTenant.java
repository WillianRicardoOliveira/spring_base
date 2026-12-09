package com.empresa.erp.domain.plataforma.tenant.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/** Observação agregada, sem efeitos sobre a fila e desabilitada por padrão. */
@Component
@ConditionalOnProperty(prefix = "app.tenant.encerramento.observabilidade", name = "habilitada", havingValue = "true")
public class ObservadorFilaEncerramentoTenant {

    private static final Logger LOG = LoggerFactory.getLogger(ObservadorFilaEncerramentoTenant.class);
    private final TransactionTemplate consulta;
    private final java.util.EnumSet<CategoriaAlerta> alertasAtivos = java.util.EnumSet.noneOf(CategoriaAlerta.class);
    private final org.springframework.context.ApplicationEventPublisher eventos;
    private final long limitePendencias;
    private final long limiteExpirados;
    private final long limiteIndeterminados;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public ObservadorFilaEncerramentoTenant(
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager transacoes,
            org.springframework.context.ApplicationEventPublisher eventos,
            @org.springframework.beans.factory.annotation.Value("${app.tenant.encerramento.observabilidade.limite-pendencias}") long limitePendencias,
            @org.springframework.beans.factory.annotation.Value("${app.tenant.encerramento.observabilidade.limite-expirados}") long limiteExpirados,
            @org.springframework.beans.factory.annotation.Value("${app.tenant.encerramento.observabilidade.limite-indeterminados}") long limiteIndeterminados) {
        if (limitePendencias <= 0 || limiteExpirados <= 0 || limiteIndeterminados <= 0) {
            throw new IllegalArgumentException("Limites de observabilidade devem ser positivos.");
        }
        this.limitePendencias = limitePendencias;
        this.limiteExpirados = limiteExpirados;
        this.limiteIndeterminados = limiteIndeterminados;
        this.eventos = eventos;
        consulta = new TransactionTemplate(transacoes);
        consulta.setReadOnly(true);
        consulta.setTimeout(3);
    }

    @Scheduled(cron = "${app.tenant.encerramento.observabilidade.cron:-}", zone = "UTC")
    public synchronized void observar() {
        try {
            Object[] dados = consulta.execute(status -> (Object[]) central.createNativeQuery("""
                    SELECT
                      (SELECT COUNT(*) FROM tenant_encerramento WHERE estado = 'EM_ANDAMENTO'),
                      (SELECT COUNT(*) FROM tenant_encerramento WHERE estado = 'RECONCILIACAO'),
                      (SELECT COUNT(*) FROM tenant_encerramento_recurso
                       WHERE estado_despacho = 'RESERVADO' AND despacho_expira_em <= UTC_TIMESTAMP(6)),
                      (SELECT COUNT(*) FROM tenant_encerramento_recurso WHERE estado_despacho = 'RECONCILIACAO')
                    """).getSingleResult());
            alertasAtivos.remove(CategoriaAlerta.INDISPONIBILIDADE);
            LOG.info("encerramento fila andamento={} reconciliacao={} despachos_expirados={} efeitos_indeterminados={}",
                    dados[0], dados[1], dados[2], dados[3]);
            alertar(CategoriaAlerta.PENDENCIAS, ((Number) dados[0]).longValue() + ((Number) dados[1]).longValue(), limitePendencias);
            alertar(CategoriaAlerta.DESPACHOS_EXPIRADOS, ((Number) dados[2]).longValue(), limiteExpirados);
            alertar(CategoriaAlerta.EFEITOS_INDETERMINADOS, ((Number) dados[3]).longValue(), limiteIndeterminados);
        } catch (RuntimeException falha) {
            alertar(CategoriaAlerta.INDISPONIBILIDADE, 1, 1);
        }
    }

    private void alertar(CategoriaAlerta categoria, long total, long limite) {
        if (total < limite) {
            alertasAtivos.remove(categoria);
        } else if (alertasAtivos.add(categoria)) {
            LOG.warn("encerramento alerta={} total={} limite={}", categoria, total, limite);
            if (!publicar(new AlertaFila(categoria, total, limite))) {
                alertasAtivos.remove(categoria);
            }
        }
    }

    private boolean publicar(AlertaFila alerta) {
        try {
            eventos.publishEvent(alerta);
            return true;
        } catch (RuntimeException falha) {
            LOG.warn("encerramento alerta={} encaminhamento=FALHA", alerta.categoria());
            return false;
        }
    }

    public enum CategoriaAlerta { PENDENCIAS, DESPACHOS_EXPIRADOS, EFEITOS_INDETERMINADOS, INDISPONIBILIDADE }

    public record AlertaFila(CategoriaAlerta categoria, long total, long limite) {
    }
}
