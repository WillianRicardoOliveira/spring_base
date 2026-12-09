package com.empresa.erp.core.tenant.conexao;

import java.time.Duration;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.BooleanSupplier;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.service.AberturaEmissaoReativacaoPort;

/** Composição opcional, exclusivamente por importação explícita. */
@ConditionalOnProperty(prefix = "app.tenant.ciclo-vida-gerenciado", name = "habilitado", havingValue = "true")
@Import({ConfiguracaoCredenciaisTenantGerenciadas.class, ConfiguracaoPersistenciaEmpresarial.class})
public class ConfiguracaoCicloVidaTenantGerenciado {

    @Bean
    ConfiguracaoRevogacaoSuspensaoIsolada.AcionadorRevogacao acionadorRevogacaoGerenciado(
            Environment ambiente, PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools,
            OperacaoProvisionamentoTenantPlataformaRepository operacoes, CheckpointRevogacaoSessoesTenant checkpoint,
            RegistroObservacaoProvisionamento registro, FonteCredenciaisTenantGerenciadasPort fonte,
            ResolvedorCredencialBancoTenantPort runtime,
            @org.springframework.beans.factory.annotation.Qualifier("plataformaDataSource") javax.sql.DataSource central) {
        GrantsProvisionamentoTenant.exigirAuditoriaEssencial(central, ambiente,
                GrantsProvisionamentoTenant.FluxoAuditoria.REVOGACAO);
        var observacao = ConfiguracaoCredenciaisTenantGerenciadas.exigirEscopo(fonte, Escopo.OBSERVACAO);
        var revogacao = ConfiguracaoCredenciaisTenantGerenciadas.exigirEscopo(fonte, Escopo.REVOGACAO);
        var reativacao = ConfiguracaoCredenciaisTenantGerenciadas.exigirEscopo(fonte, Escopo.REATIVACAO);
        Set<ResolvedorCredencialBancoTenantPort> resolvedores = Collections.newSetFromMap(new IdentityHashMap<>());
        Collections.addAll(resolvedores, runtime, observacao, revogacao, reativacao);
        if (resolvedores.size() != 4) {
            throw new IllegalStateException("A composicao gerenciada exige resolvedores segregados por escopo.");
        }
        var sonda = new SondaObservacaoProvisionamentoMySql(politica, pools.parametrosPool(), observacao, 1);
        var conexoes = new ConexaoRevogacaoSuspensaoMySql(politica, pools.parametrosPool(), registro, sonda,
                operacoes, revogacao, reativacao, checkpoint, ambiente.getRequiredProperty("app.tenant.revogacao.host-conta"));
        return new ConfiguracaoRevogacaoSuspensaoIsolada.AcionadorRevogacao(
                checkpoint, conexoes, Duration.ofSeconds(15), (pendencia, limite) -> true);
    }

    @Bean
    AberturaEmissaoReativacaoPort aberturaReativacaoGerenciada(
            ConfiguracaoRevogacaoSuspensaoIsolada.AcionadorRevogacao acionador, Prontidao prontidao) {
        return acionador.abertura((alvo, prazo, vigente) ->
                prontidao.confirmar(alvo.operacao(), alvo.destino(), prazo, vigente));
    }

    /** Integração obrigatória. Confirma integralmente a prontidão antes de abrir a emissão. */
    public interface Prontidao {
        boolean confirmar(long operacao, MetadadosConexaoTenant destino, long prazoNanoTime, BooleanSupplier vigente);
    }
}
