package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.EnumMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import java.util.function.Supplier;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Sinais por etapa e resultado, sem identificadores de tenants, recursos ou operadores. */
@Component
public class MonitorEncerramentoTenant {

    private static final Logger LOG = LoggerFactory.getLogger(MonitorEncerramentoTenant.class);
    private final EnumMap<Etapa, EnumMap<Situacao, LongAdder>> contadores = new EnumMap<>(Etapa.class);

    public MonitorEncerramentoTenant(MeterRegistry registry) {
        for (Etapa etapa : Etapa.values()) {
            var resultados = new EnumMap<Situacao, LongAdder>(Situacao.class);
            for (Situacao situacao : Situacao.values()) {
                var contador = new LongAdder();
                resultados.put(situacao, contador);
                FunctionCounter.builder(
                        "erp.dpt.encerramento.eventos", contador, LongAdder::sum)
                        .baseUnit("events")
                        .description("Eventos de encerramento por etapa e situação.")
                        .tag("etapa", etapa.name())
                        .tag("situacao", situacao.name())
                        .register(registry);
            }
            contadores.put(etapa, resultados);
        }
    }

    public <T> T observar(Etapa etapa, Supplier<T> operacao, Function<T, Situacao> classificar) {
        T resultado;
        try {
            resultado = operacao.get();
        } catch (org.springframework.security.access.AccessDeniedException falha) {
            registrar(etapa, Situacao.REJEITADO);
            throw falha;
        } catch (RuntimeException falha) {
            registrar(etapa, Situacao.FALHA);
            throw falha;
        }
        Situacao situacao;
        try {
            situacao = java.util.Objects.requireNonNull(classificar.apply(resultado));
        } catch (RuntimeException falha) {
            registrar(etapa, Situacao.FALHA_CLASSIFICACAO);
            return resultado;
        }
        registrar(etapa, situacao);
        return resultado;
    }

    @org.springframework.transaction.event.TransactionalEventListener
    public void contencaoConfirmada(SuspensaoTenantService.TenantSuspenso evento) {
        registrar(Etapa.CONTENCAO_CENTRAL, Situacao.CONFIRMADO);
    }

    @org.springframework.transaction.event.TransactionalEventListener
    public void revogacaoConfirmada(
            com.empresa.erp.core.tenant.conexao.CheckpointRevogacaoSessoesTenant.RevogacaoConfirmada evento) {
        registrar(Etapa.REVOGACAO_CONFIRMADA, Situacao.CONFIRMADO);
    }

    @org.springframework.transaction.event.TransactionalEventListener
    public void reativacaoConfirmada(ReativacaoTenantCatalogo.ReativacaoConfirmada evento) {
        registrar(Etapa.REATIVACAO_CONFIRMADA, Situacao.CONFIRMADO);
    }

    public long total(Etapa etapa, Situacao situacao) {
        return contadores.get(etapa).get(situacao).sum();
    }

    private void registrar(Etapa etapa, Situacao situacao) {
        contadores.get(etapa).get(situacao).increment();
        if (situacao == Situacao.FALHA || situacao == Situacao.FALHA_CLASSIFICACAO
                || situacao == Situacao.INDETERMINADO
                || situacao == Situacao.INFRAESTRUTURA_INDISPONIVEL) {
            LOG.warn("encerramento etapa={} resultado={}", etapa, situacao);
        } else if (situacao == Situacao.CONFIRMADO) {
            LOG.info("encerramento etapa={} resultado={}", etapa, situacao);
        } else {
            LOG.debug("encerramento etapa={} resultado={}", etapa, situacao);
        }
    }

    public enum Etapa { RETIRADA, RECONCILIACAO, CONTENCAO_CENTRAL, REVOGACAO_CONFIRMADA, REATIVACAO_CONFIRMADA }
    public enum Situacao {
        CONFIRMADO, PENDENTE, REJEITADO, INDETERMINADO,
        INFRAESTRUTURA_INDISPONIVEL, FALHA, FALHA_CLASSIFICACAO
    }
}
