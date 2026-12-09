package com.empresa.erp.domain.plataforma.tenant.provisionamento;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.CodigoFalha;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Posse;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Comando;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository.Cursor;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Coordena um lote interno de etapas aptas. A chamada é explícita e depende
 * de um adaptador autorizado. O coordenador não ativa o tenant.
 */
@Service
public class CoordenadorProvisionamentoTenant {

    private final OperacaoProvisionamentoTenantPlataformaRepository operacoes;
    private final ObjectProvider<EfeitosExternosProvisionamentoTenantPort> efeitos;
    private final TransactionTemplate leituraCentral;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager entityManager;

    public CoordenadorProvisionamentoTenant(OperacaoProvisionamentoTenantPlataformaRepository operacoes,
            ObjectProvider<EfeitosExternosProvisionamentoTenantPort> efeitos,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager plataforma) {
        this.operacoes = operacoes;
        this.efeitos = efeitos;
        leituraCentral = new TransactionTemplate(plataforma);
        leituraCentral.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        leituraCentral.setReadOnly(true);
    }

    public ResultadoLote processarLote(UUID executor, Cursor cursor, Limites limites) {
        if (executor == null || limites == null) {
            throw new IllegalArgumentException("Executor e limites de provisionamento obrigatorios.");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("O processamento exige uma chamada sem transacao externa.");
        }
        var porta = efeitos.getIfAvailable();
        if (porta == null) {
            throw new IllegalStateException("Executor externo de provisionamento indisponivel.");
        }

        var candidatas = operacoes.buscarAptas(cursor, limites.tamanhoLote(), limites.limiteTentativas());
        int adquiridas = 0;
        int avancadas = 0;
        for (var candidata : candidatas) {
            var posse = operacoes.adquirirExecucao(candidata.cursor().id(), candidata.etapa(), candidata.geracao(),
                    executor, limites.vigenciaMillis(), limites.limiteTentativas());
            if (posse.isPresent()) {
                adquiridas++;
                if (processarEtapa(porta, posse.orElseThrow(), limites)) {
                    avancadas++;
                }
            }
        }

        Cursor proximoCursor = candidatas.size() < limites.tamanhoLote()
                ? null : candidatas.get(candidatas.size() - 1).cursor();
        return new ResultadoLote(proximoCursor, candidatas.size(), adquiridas, avancadas);
    }

    private boolean processarEtapa(EfeitosExternosProvisionamentoTenantPort porta, Posse posse, Limites limites) {
        Comando observacao = despachoVigente(posse, limites.prazoExternoMillis());
        if (observacao == null) {
            return false;
        }
        var modalidade = operacoes.consultarModalidade(observacao.identidade());
        if (modalidade.isEmpty()) {
            operacoes.exigirReconciliacao(posse, CodigoFalha.EFEITO_INDETERMINADO);
            return false;
        }

        EstadoEfeito estado;
        try {
            estado = porta.observar(observacao);
        } catch (RuntimeException falha) {
            operacoes.exigirReconciliacao(posse, CodigoFalha.EFEITO_INDETERMINADO);
            return false;
        }

        if (estado == EstadoEfeito.CONCLUIDO_CONFIRMADO) {
            return operacoes.concluirEtapa(posse);
        }
        if (estado != EstadoEfeito.AUSENTE_CONFIRMADO || modalidade.orElseThrow().bloqueiaDespacho(posse.etapa())) {
            encaminharReconciliacao(posse, estado);
            return false;
        }

        // Renova condicionalmente entre efeitos, sempre limitada pelo prazo automático.
        if (!operacoes.renovarExecucao(posse, limites.vigenciaMillis())) {
            return false;
        }
        Comando execucao = despachoVigente(posse, limites.prazoExternoMillis());
        if (execucao == null) {
            return false;
        }
        try {
            estado = porta.executar(execucao);
        } catch (RuntimeException falha) {
            operacoes.exigirReconciliacao(posse, CodigoFalha.EFEITO_INDETERMINADO);
            return false;
        }

        if (estado == EstadoEfeito.CONCLUIDO_CONFIRMADO) {
            return operacoes.concluirEtapa(posse);
        }
        if (estado == EstadoEfeito.AUSENTE_CONFIRMADO) {
            CodigoFalha codigo = posse.etapa() == Etapa.ENVIAR_CONVITE
                    ? CodigoFalha.CONVITE : CodigoFalha.INFRAESTRUTURA;
            operacoes.reagendarFalhaConfirmada(posse, codigo, limites.atrasoRetentativaMillis(),
                    limites.limiteTentativas());
        } else {
            encaminharReconciliacao(posse, estado);
        }
        return false;
    }

    private void encaminharReconciliacao(Posse posse, EstadoEfeito estado) {
        CodigoFalha codigo = estado == EstadoEfeito.CONFLITO_DE_PROPRIEDADE
                ? CodigoFalha.CONFLITO : CodigoFalha.EFEITO_INDETERMINADO;
        operacoes.exigirReconciliacao(posse, codigo);
    }

    private Comando despachoVigente(Posse posse, int prazoExternoMillis) {
        long inicio = System.nanoTime();
        Object[] linha = leituraCentral.execute(status -> (Object[]) entityManager.createNativeQuery("""
                        SELECT tenant_id, localizacao_id,
                               TIMESTAMPDIFF(MICROSECOND, UTC_TIMESTAMP(6), execucao_expira_em)
                        FROM tenant_provisionamento_operacao
                        WHERE id = :id AND estado = 'EM_EXECUCAO' AND etapa = :etapa
                          AND geracao_execucao = :geracao AND executor_id = :executor
                          AND execucao_expira_em > UTC_TIMESTAMP(6)
                          AND prazo_automatico_em > UTC_TIMESTAMP(6)
                        """)
                .setParameter("id", posse.operacaoId())
                .setParameter("etapa", posse.etapa().name())
                .setParameter("geracao", posse.geracao())
                .setParameter("executor", binario(posse.executorId()))
                .getSingleResultOrNull());
        if (linha == null) {
            return null;
        }

        long limiteMicros = Math.min(prazoExternoMillis * 1_000L, ((Number) linha[2]).longValue());
        long restanteNanos = limiteMicros * 1_000L - (System.nanoTime() - inicio);
        if (restanteNanos <= 0) {
            return null;
        }
        var identidade = new Identidade(posse.operacaoId(), ((Number) linha[0]).longValue(),
                ((Number) linha[1]).longValue(), posse.etapa());
        return new Comando(identidade, posse, Duration.ofNanos(restanteNanos));
    }

    private static byte[] binario(UUID valor) {
        return ByteBuffer.allocate(16).putLong(valor.getMostSignificantBits())
                .putLong(valor.getLeastSignificantBits()).array();
    }

    public record Limites(int tamanhoLote, int limiteTentativas, int vigenciaMillis,
            int prazoExternoMillis, int atrasoRetentativaMillis) {
        public Limites {
            if (tamanhoLote <= 0 || limiteTentativas <= 0 || vigenciaMillis <= 0
                    || prazoExternoMillis <= 0 || prazoExternoMillis >= vigenciaMillis
                    || atrasoRetentativaMillis <= 0) {
                throw new IllegalArgumentException("Limites de provisionamento invalidos.");
            }
        }
    }

    public record ResultadoLote(Cursor proximoCursor, int selecionadas, int adquiridas, int avancadas) {
    }
}
