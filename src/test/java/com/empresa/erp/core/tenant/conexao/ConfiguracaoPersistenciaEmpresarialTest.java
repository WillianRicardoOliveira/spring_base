package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.orm.jpa.JpaTransactionManager;

import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;

import jakarta.persistence.EntityManagerFactory;

class ConfiguracaoPersistenciaEmpresarialTest {

    @TempDir
    Path temporario;

    private final ContextoTenant contextoTenant = mock(ContextoTenant.class);
    private final ValidadorSchemaTenant validador = mock(ValidadorSchemaTenant.class);
    private final LocalizacaoBancoTenantPlataformaRepository catalogo =
            mock(LocalizacaoBancoTenantPlataformaRepository.class);

    @Test
    void asConfiguracoesSaoDisponiveisSomentePorImportacaoExplicita() {
        var scanner = new ClassPathScanningCandidateComponentProvider(true);
        assertThat(scanner.findCandidateComponents(ConfiguracaoPersistenciaEmpresarial.class.getPackageName()))
                .extracting(BeanDefinition::getBeanClassName)
                .doesNotContain(ConfiguracaoPersistenciaEmpresarial.class.getName(),
                        ConfiguracaoPersistenciaEmpresarial.CredenciaisDpapiDesenvolvimento.class.getName(),
                        ConfiguracaoGerenciadorPoolsTenant.class.getName());

        new ApplicationContextRunner().run(contexto -> assertThat(contexto)
                .doesNotHaveBean(ConfiguracaoPersistenciaEmpresarial.class)
                .doesNotHaveBean(GerenciadorPoolsTenant.class)
                .doesNotHaveBean("tenantEntityManagerFactory"));
    }

    @Test
    void falhaQuandoOAdaptadorObrigatorioNaoFoiFornecido() throws Exception {
        composicao().run(contexto -> {
            assertThat(contexto).hasFailed();
            assertThat(contexto.getStartupFailure()).hasRootCauseInstanceOf(NoSuchBeanDefinitionException.class)
                    .hasStackTraceContaining(ResolvedorCredencialBancoTenantPort.class.getName());
        });
        verifyNoInteractions(catalogo, validador);
    }

    @Test
    void aceitaOutroFornecedorCriaPoolsSobDemandaEEncerraUmaUnicaVez() throws Exception {
        var credenciais = mock(ResolvedorCredencialBancoTenantPort.class);
        var gerenciadorObservado = new AtomicReference<GerenciadorPoolsTenant>();
        var fabricaObservada = new AtomicReference<EntityManagerFactory>();

        composicao().withBean(ResolvedorCredencialBancoTenantPort.class, () -> credenciais)
                .withInitializer(contexto -> contexto.getBeanFactory().addBeanPostProcessor(
                        new BeanPostProcessor() {
                            @Override
                            public Object postProcessAfterInitialization(Object bean, String nome) {
                                if (bean instanceof GerenciadorPoolsTenant gerenciador) {
                                    var observado = spy(gerenciador);
                                    gerenciadorObservado.set(observado);
                                    return observado;
                                }
                                return bean;
                            }
                        }))
                .run(contexto -> {
                    assertThat(contexto).hasNotFailed()
                            .hasSingleBean(ResolvedorCredencialBancoTenantPort.class)
                            .hasSingleBean(GerenciadorPoolsTenant.class)
                            .doesNotHaveBean(ProvedorConexaoTenant.class)
                            .doesNotHaveBean(ResolvedorCredencialBancoTenantDpapi.class)
                            .doesNotHaveBean(DataSource.class)
                            .doesNotHaveBean("plataformaEntityManagerFactory")
                            .doesNotHaveBean("plataformaTransactionManager");

                    var fabrica = contexto.getBean("tenantEntityManagerFactory", EntityManagerFactory.class);
                    fabricaObservada.set(fabrica);
                    assertThat(fabrica.isOpen()).isTrue();
                    assertThat(contexto.getBean("tenantTransactionManager", JpaTransactionManager.class)
                            .getEntityManagerFactory()).isSameAs(fabrica);
                    assertThat(contexto.getBean("gerenciadorPoolsTenantShutdown")).isNotNull();
                });

        assertThat(fabricaObservada.get().isOpen()).isFalse();
        verify(gerenciadorObservado.get(), times(1)).encerrar();
        verifyNoInteractions(credenciais, catalogo, validador);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "test", "homologacao", "prod", "dev,homologacao", "dev,prod"})
    void dpapiNuncaERegistradoForaDeDesenvolvimentoExclusivo(String perfis) {
        var runner = dpapi(perfis);
        runner.run(contexto -> {
            if (perfis.startsWith("dev,")) {
                assertThat(contexto).hasFailed();
                assertThat(contexto.getStartupFailure()).hasRootCauseMessage(
                        "Credenciais DPAPI restritas ao desenvolvimento Windows.");
            } else {
                assertThat(contexto).hasNotFailed().doesNotHaveBean(ResolvedorCredencialBancoTenantPort.class);
            }
        });
    }

    @Test
    @EnabledOnOs({OS.LINUX, OS.MAC})
    void rejeitaDevForaDoWindows() {
        dpapi("dev").run(contexto -> {
            assertThat(contexto).hasFailed();
            assertThat(contexto.getStartupFailure()).hasRootCauseMessage(
                    "Credenciais DPAPI restritas ao desenvolvimento Windows.");
        });
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void importaAdaptadorEmDevWindowsSemLerDiretorioOuIniciarProcesso() {
        dpapi("dev").withPropertyValues(
                "app.tenant.credenciais-dpapi.diretorio=C:/dpt-fixture-config-nao-utilizada",
                "app.tenant.credenciais-dpapi.prazo=PT2S",
                "app.tenant.credenciais-dpapi.concorrencia-maxima=1"
        ).run(contexto -> {
            assertThat(contexto).hasNotFailed().hasSingleBean(ResolvedorCredencialBancoTenantPort.class);
            assertThat(contexto.getBean(ResolvedorCredencialBancoTenantPort.class))
                    .isInstanceOf(ResolvedorCredencialBancoTenantDpapi.class);
        });
    }

    private ApplicationContextRunner composicao() throws Exception {
        String truststore = Files.createFile(temporario.resolve("truststore.p12")).toUri().toASCIIString();
        return new ApplicationContextRunner()
                .withBean(ContextoTenant.class, () -> contextoTenant)
                .withBean(ValidadorSchemaTenant.class, () -> validador)
                .withBean("localizacaoBancoTenantPlataformaRepository",
                        LocalizacaoBancoTenantPlataformaRepository.class, () -> catalogo)
                .withPropertyValues(propriedades(truststore))
                .withUserConfiguration(ConfiguracaoPersistenciaEmpresarial.class);
    }

    private static ApplicationContextRunner dpapi(String perfis) {
        return new ApplicationContextRunner()
                .withInitializer(contexto -> contexto.getEnvironment().setActiveProfiles(
                        perfis.isEmpty() ? new String[0] : perfis.split(",")))
                .withUserConfiguration(ConfiguracaoPersistenciaEmpresarial.CredenciaisDpapiDesenvolvimento.class);
    }

    private static String[] propriedades(String truststore) {
        String[] pools = {
                "limite-conexoes-instancia=3", "limite-conexoes-servidor=3",
                "limite-conexoes-por-tenant=2", "limite-quantidade-pools=4",
                "limite-criacoes-simultaneas=2", "limite-encerramentos-simultaneos=1",
                "intervalo-verificacao-pools-ociosos=5s", "retencao-pool-ocioso=10m",
                "prazo-drenagem=10s", "prazo-encerramento=15s",
                "parametros-pool.tamanho-maximo-pool=1", "parametros-pool.minimum-idle=0",
                "parametros-pool.connection-timeout-ms=5000", "parametros-pool.validation-timeout-ms=2000",
                "parametros-pool.idle-timeout-ms=0", "parametros-pool.max-lifetime-ms=300000",
                "parametros-pool.keepalive-time-ms=0", "parametros-pool.initialization-fail-timeout-ms=3000",
                "parametros-pool.timeout-conexao-jdbc-ms=2000", "parametros-pool.timeout-socket-jdbc-ms=3000",
                "parametros-pool.versoes-tls=TLSv1.2,TLSv1.3",
                "parametros-pool.truststore-uri=" + truststore,
                "parametros-pool.truststore-tipo=PKCS12", "parametros-pool.truststore-senha=fixture-sem-jdbc"
        };
        return java.util.stream.Stream.concat(Arrays.stream(pools).map(chave -> "app.tenant.pools." + chave),
                java.util.stream.Stream.of(
                        "app.tenant.destinos.ambiente=DESENVOLVIMENTO",
                        "app.tenant.destinos.loopback-autorizado=true",
                        "app.tenant.destinos.destinos-por-servidor.1.hostname=localhost",
                        "app.tenant.destinos.destinos-por-servidor.1.porta=63265",
                        "app.tenant.destinos.destinos-por-servidor.1.enderecos-autorizados[0]=127.0.0.1"
                )).toArray(String[]::new);
    }
}
