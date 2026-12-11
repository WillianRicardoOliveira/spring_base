package com.empresa.erp.domain.plataforma.tenant.service;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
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
    private final AtomicReference<LeituraFila> leitura =
            new AtomicReference<>(LeituraFila.inicial());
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
            @org.springframework.beans.factory.annotation.Value("${app.tenant.encerramento.observabilidade.limite-indeterminados}") long limiteIndeterminados,
            MeterRegistry registry) {
        if (limitePendencias <= 0 || limiteExpirados <= 0 || limiteIndeterminados <= 0) {
            throw new IllegalArgumentException("Limites de observabilidade devem ser positivos.");
        }
        this.limitePendencias = limitePendencias;
        this.limiteExpirados = limiteExpirados;
        this.limiteIndeterminados = limiteIndeterminados;
        this.eventos = eventos;
        registrarMetricas(registry);
        consulta = new TransactionTemplate(transacoes);
        consulta.setReadOnly(true);
        consulta.setTimeout(3);
    }

    private void registrarMetricas(MeterRegistry registry) {
        for (TipoFila tipo : TipoFila.values()) {
            Gauge.builder("erp.dpt.encerramento.fila", leitura,
                    atual -> atual.get().valor(tipo))
                    .tag("tipo", tipo.name())
                    .register(registry);
        }
        Gauge.builder("erp.dpt.encerramento.observacao.disponivel", leitura,
                atual -> atual.get().disponivel() ? 1.0 : 0.0)
                .register(registry);
        Gauge.builder("erp.dpt.encerramento.observacao.ultima_leitura_epoch_seconds", leitura,
                atual -> atual.get().ultimaLeituraEpochSeconds())
                .register(registry);
    }

    @Scheduled(cron = "${app.tenant.encerramento.observabilidade.cron:-}", zone = "UTC")
    public synchronized void observar() {
        leitura.updateAndGet(LeituraFila::marcarIndisponivel);
        try {
            Object[] dados = consulta.execute(status -> (Object[]) central.createNativeQuery("""
                    SELECT
                      (SELECT COUNT(*) FROM tenant_encerramento WHERE estado = 'EM_ANDAMENTO'),
                      (SELECT COUNT(*) FROM tenant_encerramento WHERE estado = 'RECONCILIACAO'),
                      (SELECT COUNT(*) FROM tenant_encerramento_recurso
                       WHERE estado_despacho = 'RESERVADO' AND despacho_expira_em <= UTC_TIMESTAMP(6)),
                      (SELECT COUNT(*) FROM tenant_encerramento_recurso WHERE estado_despacho = 'RECONCILIACAO')
                    """).getSingleResult());
            if (dados == null || dados.length != 4) {
                throw new IllegalStateException("Leitura agregada da fila inválida.");
            }
            long andamento = ((Number) java.util.Objects.requireNonNull(dados[0])).longValue();
            long reconciliacao = ((Number) java.util.Objects.requireNonNull(dados[1])).longValue();
            long despachosExpirados = ((Number) java.util.Objects.requireNonNull(dados[2])).longValue();
            long efeitosIndeterminados = ((Number) java.util.Objects.requireNonNull(dados[3])).longValue();
            leitura.set(new LeituraFila(andamento, reconciliacao, despachosExpirados,
                    efeitosIndeterminados, Instant.now().getEpochSecond(), true));
            alertasAtivos.remove(CategoriaAlerta.INDISPONIBILIDADE);
            LOG.info("encerramento fila andamento={} reconciliacao={} despachos_expirados={} efeitos_indeterminados={}",
                    andamento, reconciliacao, despachosExpirados, efeitosIndeterminados);
            alertar(CategoriaAlerta.PENDENCIAS, andamento + reconciliacao, limitePendencias);
            alertar(CategoriaAlerta.DESPACHOS_EXPIRADOS, despachosExpirados, limiteExpirados);
            alertar(CategoriaAlerta.EFEITOS_INDETERMINADOS, efeitosIndeterminados, limiteIndeterminados);
        } catch (RuntimeException falha) {
            leitura.updateAndGet(LeituraFila::marcarIndisponivel);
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

    private enum TipoFila {
        ANDAMENTO, RECONCILIACAO, DESPACHOS_EXPIRADOS, EFEITOS_INDETERMINADOS
    }

    private record LeituraFila(
            long andamento,
            long reconciliacao,
            long despachosExpirados,
            long efeitosIndeterminados,
            long ultimaLeituraEpochSeconds,
            boolean disponivel) {

        private static LeituraFila inicial() {
            return new LeituraFila(0, 0, 0, 0, 0, false);
        }

        private LeituraFila marcarIndisponivel() {
            return new LeituraFila(andamento, reconciliacao, despachosExpirados,
                    efeitosIndeterminados, ultimaLeituraEpochSeconds, false);
        }

        private double valor(TipoFila tipo) {
            if (!disponivel) {
                return Double.NaN;
            }
            return switch (tipo) {
                case ANDAMENTO -> andamento;
                case RECONCILIACAO -> reconciliacao;
                case DESPACHOS_EXPIRADOS -> despachosExpirados;
                case EFEITOS_INDETERMINADOS -> efeitosIndeterminados;
            };
        }
    }

    public enum CategoriaAlerta { PENDENCIAS, DESPACHOS_EXPIRADOS, EFEITOS_INDETERMINADOS, INDISPONIBILIDADE }

    public record AlertaFila(CategoriaAlerta categoria, long total, long limite) {
    }
}
