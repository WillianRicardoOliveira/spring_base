package com.empresa.erp.domain.plataforma.tenant.provisionamento;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;

import com.empresa.erp.core.tenant.conexao.GrantsProvisionamentoTenant;
import com.empresa.erp.core.tenant.conexao.IdentidadesPlataforma;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.CoordenadorProvisionamentoTenant.Limites;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository.Cursor;

/** Disponível por importação explícita. Acionamento desligado sem habilitação positiva. */
@ConditionalOnProperty(prefix = ConfiguracaoAcionamentoProvisionamentoTenant.PREFIXO,
        name = "habilitado", havingValue = "true")
public class ConfiguracaoAcionamentoProvisionamentoTenant {

    static final String PREFIXO = "app.tenant.provisionamento.acionamento";

    @Bean
    @Lazy(false)
    Acionamento acionamentoProvisionamento(CoordenadorProvisionamentoTenant coordenador,
            RecuperacaoProvisionamentoTenant recuperacao, Environment ambiente,
            List<EfeitosExternosProvisionamentoTenantPort> adaptadores,
            IdentidadesPlataforma identidades) {
        if (adaptadores.size() != 1) {
            throw new IllegalStateException(
                    "O provisionamento habilitado exige exatamente um adaptador de efeitos externos.");
        }
        int lote = inteiro(ambiente, "lote");
        int recuperacaoPorFila = inteiro(ambiente, "recuperacao-por-fila");
        if (lote < 1 || lote > 128 || recuperacaoPorFila < 1 || recuperacaoPorFila > 128) {
            throw new IllegalArgumentException("Limite de lote de provisionamento invalido.");
        }
        var limites = new Limites(lote, inteiro(ambiente, "tentativas"), inteiro(ambiente, "vigencia-ms"),
                inteiro(ambiente, "efeito-ms"), inteiro(ambiente, "retentativa-ms"));
        var finalidade = identidades.preparar(GrantsProvisionamentoTenant.FluxoAuditoria.PROVISIONAMENTO);
        return new Acionamento(coordenador, recuperacao, limites, recuperacaoPorFila, finalidade);
    }

    private static int inteiro(Environment ambiente, String campo) {
        return ambiente.getRequiredProperty(PREFIXO + "." + campo, Integer.class);
    }

    public static final class Acionamento {

        private static final Logger LOG = LoggerFactory.getLogger(Acionamento.class);
        private final UUID executor = UUID.randomUUID();
        private final ReentrantLock exclusaoLocal = new ReentrantLock();
        private final CoordenadorProvisionamentoTenant coordenador;
        private final RecuperacaoProvisionamentoTenant recuperacao;
        private final Limites limites;
        private final int recuperacaoPorFila;
        private final IdentidadesPlataforma.Finalidade finalidade;
        private Cursor cursorAptas;
        private Cursor cursorExecucoes;
        private Cursor cursorPendentes;

        private Acionamento(CoordenadorProvisionamentoTenant coordenador, RecuperacaoProvisionamentoTenant recuperacao,
                Limites limites, int recuperacaoPorFila, IdentidadesPlataforma.Finalidade finalidade) {
            this.finalidade = finalidade;
            this.coordenador = coordenador;
            this.recuperacao = recuperacao;
            this.limites = limites;
            this.recuperacaoPorFila = recuperacaoPorFila;
        }

        @Scheduled(cron = "${app.tenant.provisionamento.acionamento.cron:-}", zone = "UTC")
        public void executar() {
            finalidade.executar(this::processar);
        }

        private void processar() {
            if (!exclusaoLocal.tryLock()) {
                return;
            }
            try {
                try {
                    var lote = recuperacao.processarLote(cursorExecucoes, cursorPendentes,
                            recuperacaoPorFila, limites.limiteTentativas());
                    cursorExecucoes = lote.proximaExecucao();
                    cursorPendentes = lote.proximaPendente();
                } catch (RuntimeException falha) {
                    LOG.warn("Lote de recuperacao de provisionamento inconclusivo.");
                }
                try {
                    cursorAptas = coordenador.processarLote(executor, cursorAptas, limites).proximoCursor();
                } catch (RuntimeException falha) {
                    LOG.warn("Lote de provisionamento inconclusivo.");
                }
            } finally {
                exclusaoLocal.unlock();
            }
        }
    }
}
