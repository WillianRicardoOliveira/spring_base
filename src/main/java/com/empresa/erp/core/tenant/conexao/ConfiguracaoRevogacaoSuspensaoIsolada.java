package com.empresa.erp.core.tenant.conexao;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;

import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;

/** Importação explícita, opcional e exclusiva do ambiente isolado Windows. */
@ConditionalOnProperty(prefix = "app.tenant.revogacao", name = "habilitada", havingValue = "true")
public class ConfiguracaoRevogacaoSuspensaoIsolada {

    @Bean
    AcionadorRevogacao acionadorRevogacao(Environment ambiente, PoliticaDestinoTenantProperties politica,
            GerenciadorPoolsTenantProperties pools, OperacaoProvisionamentoTenantPlataformaRepository operacoes,
            CheckpointRevogacaoSessoesTenant checkpoint, AdaptadorObservacaoProvisionamentoMySql observacao,
            IdentidadesPlataforma identidades) {
        if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                || !System.getProperty("os.name", "").startsWith("Windows")
                || !Boolean.TRUE.equals(ambiente.getProperty("app.tenant.isolado.execucao-autorizada", Boolean.class))) {
            throw new IllegalStateException("Revogacao isolada sem autorizacao de ambiente.");
        }
        var diretorio = diretorio(ambiente, "app.tenant.revogacao.credenciais-diretorio");
        for (String chave : new String[]{"app.tenant.credenciais-dpapi.diretorio",
                "app.tenant.provisionamento.observacao.registro-diretorio", "app.tenant.provisionamento.observacao.credenciais-diretorio",
                "app.tenant.provisionamento.criacao.credenciais-diretorio", "app.tenant.provisionamento.migration.credenciais-diretorio",
                "app.tenant.provisionamento.admin.credenciais-diretorio", "app.tenant.provisionamento.convite.credenciais-diretorio",
                "app.tenant.provisionamento.fluxo-convite.credenciais-diretorio", "app.tenant.provisionamento.convite.chaves-dpapi.diretorio"}) {
            if (ambiente.getProperty(chave) != null) {
                var outro = diretorio(ambiente, chave);
                if (outro.startsWith(diretorio) || diretorio.startsWith(outro)) {
                    throw new IllegalStateException("Diretorio de revogacao deve ser exclusivo.");
                }
            }
        }
        var prazo = Duration.ofSeconds(15);
        var registro = new RegistroObservacaoProvisionamento.ArquivoProtegido(
                diretorio(ambiente, "app.tenant.provisionamento.observacao.registro-diretorio"),
                ambiente.getRequiredProperty("app.tenant.provisionamento.observacao.chave-publica-ed25519"));
        var observador = new ResolvedorCredencialBancoTenantDpapi(
                diretorio(ambiente, "app.tenant.provisionamento.observacao.credenciais-diretorio"), prazo, 1);
        var sonda = new SondaObservacaoProvisionamentoMySql(politica, pools.parametrosPool(), observador, 1);
        var segredos = new ResolvedorCredencialBancoTenantDpapi(diretorio, prazo, 1);
        var conexoes = new ConexaoRevogacaoSuspensaoMySql(politica, pools.parametrosPool(), registro, sonda,
                operacoes, segredos, segredos, checkpoint,
                ambiente.getRequiredProperty("app.tenant.revogacao.host-conta"));
        Long tenantLegado = ambiente.getProperty("app.tenant.revogacao.legado-tenant", Long.class);
        Long revisaoLegada = ambiente.getProperty("app.tenant.revogacao.legado-revisao", Long.class);
        if ((tenantLegado == null) != (revisaoLegada == null)
                || (tenantLegado != null && (tenantLegado <= 0 || revisaoLegada <= 0))) {
            throw new IllegalStateException("A transicao legada exige tenant e revisao autorizados.");
        }
        return new AcionadorRevogacao(checkpoint, conexoes, prazo, (pendencia, limite) -> {
            if (!java.util.Objects.equals(tenantLegado, pendencia.destino().tenantId())
                    || !java.util.Objects.equals(revisaoLegada, pendencia.revisao())) {
                return true;
            }
            return observacao.prepararControleLegado(pendencia, limite, () -> limite - System.nanoTime() > 0
                    && checkpoint.vigente(pendencia));
        }, identidades.preparar(GrantsProvisionamentoTenant.FluxoAuditoria.REVOGACAO));
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.tenant.reativacao", name = "habilitada", havingValue = "true")
    com.empresa.erp.domain.plataforma.tenant.service.AberturaEmissaoReativacaoPort aberturaReativacao(
            AcionadorRevogacao acionador, AdaptadorObservacaoProvisionamentoMySql observacao) {
        return acionador.abertura(observacao::confirmarProntidaoDaReativacao);
    }

    private static Path diretorio(Environment ambiente, String chave) {
        return Path.of(ambiente.getRequiredProperty(chave)).toAbsolutePath().normalize();
    }

    static final class AcionadorRevogacao {
        private final ReentrantLock trava = new ReentrantLock();
        private final CheckpointRevogacaoSessoesTenant checkpoint;
        private final ConexaoRevogacaoSuspensaoMySql conexoes;
        private final Duration prazo;
        private final java.util.function.BiPredicate<CheckpointRevogacaoSessoesTenant.Pendencia, Long> preparar;
        private final IdentidadesPlataforma.Finalidade finalidade;
        private long cursor;

        AcionadorRevogacao(CheckpointRevogacaoSessoesTenant checkpoint, ConexaoRevogacaoSuspensaoMySql conexoes,
                Duration prazo, java.util.function.BiPredicate<CheckpointRevogacaoSessoesTenant.Pendencia, Long> preparar,
                IdentidadesPlataforma.Finalidade finalidade) {
            this.finalidade = java.util.Objects.requireNonNull(finalidade);
            this.checkpoint = checkpoint;
            this.conexoes = conexoes;
            this.prazo = prazo;
            this.preparar = preparar;
        }

        com.empresa.erp.domain.plataforma.tenant.service.AberturaEmissaoReativacaoPort abertura(Prontidao prontidao) {
            com.empresa.erp.domain.plataforma.tenant.service.AberturaEmissaoReativacaoPort abertura = intencao -> {
                var alvo = checkpoint.alvoReativacao(intencao);
                if (alvo == null) {
                    return false;
                }
                long expira = System.nanoTime() + prazo.toNanos();
                java.util.function.BooleanSupplier vigente = () -> expira - System.nanoTime() > 0
                        && alvo.corresponde(checkpoint.alvoReativacao(intencao));
                return prontidao.confirmar(alvo, expira, vigente)
                        && conexoes.abrirReativacao(alvo, intencao.geracao(), expira, vigente)
                        && vigente.getAsBoolean();
            };
            return intencao -> finalidade.executar(() -> abertura.confirmarProntidaoEAbrir(intencao));
        }

        interface Prontidao {
            boolean confirmar(CheckpointRevogacaoSessoesTenant.Pendencia alvo, long prazo,
                    java.util.function.BooleanSupplier vigente);
        }

        @Scheduled(cron = "${app.tenant.revogacao.cron:-}", zone = "UTC")
        public void processar() {
            finalidade.executar(this::processarLote);
        }

        private void processarLote() {
            if (!trava.tryLock()) {
                return;
            }
            try {
                long expira = System.nanoTime() + prazo.toNanos();
                var lote = checkpoint.lotePendencias(cursor);
                long rejeitadas = 0;
                for (var linha : lote) {
                    if (expira - System.nanoTime() <= 0 || Thread.currentThread().isInterrupted()) {
                        sinalizarRejeitadas(rejeitadas);
                        return;
                    }
                    cursor = linha.tenant();
                    var pendencia = linha.pendencia();
                    if (pendencia == null) {
                        rejeitadas++;
                        continue;
                    }
                    try {
                        if (preparar.test(pendencia, expira)) {
                            conexoes.processar(pendencia, expira);
                        }
                    } catch (RuntimeException falha) {
                        LoggerFactory.getLogger(AcionadorRevogacao.class).warn(
                                "Lote de revogacao nao confirmado (tipo={}).", falha.getClass().getSimpleName());
                    }
                }
                sinalizarRejeitadas(rejeitadas);
                if (lote.size() < CheckpointRevogacaoSessoesTenant.LIMITE_LOTE) {
                    cursor = 0;
                }
            } finally {
                trava.unlock();
            }
        }

        private static void sinalizarRejeitadas(long total) {
            if (total > 0) {
                LoggerFactory.getLogger(AcionadorRevogacao.class).warn("Revogacao pendencias_invalidas={}", total);
            }
        }
    }
}
