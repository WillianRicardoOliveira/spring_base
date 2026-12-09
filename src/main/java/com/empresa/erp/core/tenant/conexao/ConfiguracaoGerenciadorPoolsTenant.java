package com.empresa.erp.core.tenant.conexao;

import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;

/**
 * Registra explicitamente o gerenciamento dos pools empresariais.
 *
 * <p>Esta classe não participa do component scan. O contexto que habilitar o
 * roteamento empresarial deverá importá-la explicitamente.</p>
 */
@EnableConfigurationProperties({
        GerenciadorPoolsTenantProperties.class,
        PoliticaDestinoTenantProperties.class
})
public class ConfiguracaoGerenciadorPoolsTenant {

    /**
     * Cria o gerenciador dos pools empresariais.
     *
     * @param propriedades - Limites e prazos obrigatórios dos pools.
     * @param contextoTenant - Contexto confiável do tenant da requisição.
     * @param repositorioCentral - Consulta central dos metadados do tenant.
     * @param politicaDestino - Destinos externos autorizados.
     * @param resolvedorCredenciais - Fonte obrigatória das credenciais e da
     *        confirmação de autorização de suas versões.
     * @param validadorSchema - Validador do histórico Flyway e do schema JPA.
     * @return Gerenciador dos pools empresariais.
     */
    @Bean(name = "gerenciadorPoolsTenant")
    GerenciadorPoolsTenant gerenciadorPoolsTenant(
            GerenciadorPoolsTenantProperties propriedades,
            ContextoTenant contextoTenant,
            @Qualifier("localizacaoBancoTenantPlataformaRepository")
            LocalizacaoBancoTenantPlataformaRepository repositorioCentral,
            PoliticaDestinoTenantProperties politicaDestino,
            ResolvedorCredencialBancoTenantPort resolvedorCredenciais,
            ValidadorSchemaTenant validadorSchema
    ) {
        return new GerenciadorPoolsTenant(
                propriedades,
                contextoTenant,
                repositorioCentral,
                politicaDestino,
                resolvedorCredenciais,
                validadorSchema
        );
    }

    /**
     * Conecta o encerramento do gerenciador ao fechamento do contexto Spring.
     *
     * @param gerenciadorPoolsTenant - Gerenciador que deve ser encerrado.
     * @return Callback que verifica o resultado do encerramento.
     */
    @Bean
    DisposableBean gerenciadorPoolsTenantShutdown(
            GerenciadorPoolsTenant gerenciadorPoolsTenant
    ) {
        return new EncerramentoGerenciadorPoolsTenant(
                gerenciadorPoolsTenant
        );
    }

    @Bean
    Supplier<ProvedorConexaoTenant> provedorConexaoPersistenciaTenant(
            GerenciadorPoolsTenant gerenciador, ContextoTenant contextoTenant) {
        return () -> new ProvedorConexaoTenant(gerenciador, contextoTenant);
    }

    @Bean
    ObservadorSuspensaoTenant observadorSuspensaoTenant(GerenciadorPoolsTenant gerenciador) {
        return new ObservadorSuspensaoTenant(gerenciador);
    }

    static final class ObservadorSuspensaoTenant {
        private static final Logger LOG = LoggerFactory.getLogger(ObservadorSuspensaoTenant.class);
        private final GerenciadorPoolsTenant gerenciador;

        ObservadorSuspensaoTenant(GerenciadorPoolsTenant gerenciador) {
            this.gerenciador = gerenciador;
        }

        @org.springframework.transaction.event.TransactionalEventListener
        public void suspensaoConfirmada(
                com.empresa.erp.domain.plataforma.tenant.service.SuspensaoTenantService.TenantSuspenso evento) {
            try {
                gerenciador.suspenderTenantLocal(evento.tenantId(), evento.revisaoCatalogo());
                boolean concluida = gerenciador.drenagemLocalConcluida(evento.tenantId(), evento.revisaoCatalogo());
                LOG.debug("suspensao observacao_drenagem_local={}", concluida ? "CONCLUIDA" : "PENDENTE");
            } catch (RuntimeException falha) {
                LOG.warn("suspensao observacao_drenagem_local=INDISPONIVEL");
            }
        }
    }

    private static final class EncerramentoGerenciadorPoolsTenant
            implements DisposableBean {

        private static final Logger LOGGER =
                LoggerFactory.getLogger(
                        EncerramentoGerenciadorPoolsTenant.class
                );

        private final GerenciadorPoolsTenant gerenciador;

        private EncerramentoGerenciadorPoolsTenant(
                GerenciadorPoolsTenant gerenciador
        ) {
            this.gerenciador = gerenciador;
        }

        @Override
        public void destroy() {
            try {
                if (!gerenciador.encerrar()) {
                    LOGGER.warn(
                            "O encerramento dos pools empresariais "
                                    + "não terminou dentro do prazo."
                    );
                }
            } catch (RuntimeException falha) {
                LOGGER.error(
                        "Falha durante o encerramento dos pools empresariais "
                                + "(tipo={}).",
                        falha.getClass().getSimpleName()
                );
            }
        }
    }
}