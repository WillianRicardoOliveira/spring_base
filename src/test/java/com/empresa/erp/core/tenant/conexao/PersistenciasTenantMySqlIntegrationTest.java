package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.hibernate.boot.model.naming.ImplicitNamingStrategyJpaCompliantImpl;
import org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jpa.EntityManagerFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockServletContext;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.persistencia.plataforma.config.PersistenciaPlataformaConfig;
import com.empresa.erp.core.persistencia.tenant.config.PersistenciaTenantConfig;
import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.core.tenant.contexto.ResolvedorIdentificadorTenant;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.model.TenantModel;
import com.empresa.erp.domain.plataforma.usuario.repository.UsuarioPlataformaRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

/**
 * Verifica as duas unidades JPA com fixtures somente de leitura no MySQL
 * isolado. O catálogo precisa apontar dois tenants ativados pelo serviço para as fixtures
 * empresariais e referenciar as credenciais declaradas neste teste.
 */
@EnabledIfSystemProperty(named = "dpt.mysql.persistencias", matches = "true")
@Timeout(120)
@org.junit.jupiter.api.Tag("integracao-externa")
class PersistenciasTenantMySqlIntegrationTest {

    private static final String HOST = "dpt-mysql.test";
    private static final String UUID = "a532de74-ef42-11f1-8346-f854f684813e";
    private static final String REFERENCIA_A = "referencia-integracao-a";
    private static final String REFERENCIA_B = "referencia-integracao-b";

    @Test
    void isolaUnidadesTransacoesETenantsSemBancoEmpresarialPadrao() throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");

        GerenciadorPoolsTenantMySqlFixture.verificarResolucaoLocal();
        String bancoCentral = ambiente("DPT_IT_JPA_CENTRAL_SCHEMA");
        long tenantA = tenantAtivado("DPT_IT_JPA_TENANT_A_ID");
        long tenantB = tenantAtivado("DPT_IT_JPA_TENANT_B_ID");
        assertThat(tenantA).isNotEqualTo(tenantB);
        String bancoA = bancoOnboarding("DPT_IT_JPA_TENANT_A_SCHEMA");
        String bancoB = bancoOnboarding("DPT_IT_JPA_TENANT_B_SCHEMA");
        assertThat(bancoA).isNotEqualTo(bancoB);
        long idOrganizacao = tenantAtivado("DPT_IT_JPA_ORGANIZACAO_ID_COMUM");
        assertThat(bancoCentral.matches("[a-z][a-z0-9_]{0,63}")
                && !List.of(bancoA, bancoB, "mysql", "sys", "information_schema",
                        "performance_schema").contains(bancoCentral)).isTrue();

        try (var contexto = new AnnotationConfigWebApplicationContext()) {
            contexto.setServletContext(new MockServletContext());
            // Os parâmetros de conexão vêm exclusivamente da fixture opt-in.
            var fontes = contexto.getEnvironment().getPropertySources();
            fontes.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            fontes.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
            fontes.addFirst(new MapPropertySource("fixture-jpa-isolada", propriedades(bancoCentral)));

            contexto.register(InfraestruturaJpa.class, PersistenciaPlataformaConfig.class,
                    com.empresa.erp.core.persistencia.plataforma.config.ConfiguracaoFlywayPlataforma.class,
                    PersistenciaTenantConfig.class, ConfiguracaoGerenciadorPoolsTenant.class,
                    ValidadorSchemaTenant.class, ContextoTenant.class,
                    ResolvedorIdentificadorTenant.class);
            contexto.refresh();

            var central = contexto.getBean("plataformaEntityManagerFactory", EntityManagerFactory.class);
            var empresarial = contexto.getBean("tenantEntityManagerFactory", EntityManagerFactory.class);
            var txCentral = contexto.getBean("plataformaTransactionManager", JpaTransactionManager.class);
            var txEmpresarial = contexto.getBean("tenantTransactionManager", JpaTransactionManager.class);

            assertThat(central).isNotSameAs(empresarial);
            assertThat(txCentral).isNotSameAs(txEmpresarial);
            assertThat(txCentral.getEntityManagerFactory()).isSameAs(central);
            assertThat(txEmpresarial.getEntityManagerFactory()).isSameAs(empresarial);
            assertThatThrownBy(() -> central.getMetamodel().entity(OrganizacaoModel.class))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> empresarial.getMetamodel().entity(TenantModel.class))
                    .isInstanceOf(IllegalArgumentException.class);

            verificarCentral(contexto, bancoCentral, central, empresarial, txCentral, tenantA, tenantB, bancoA, bancoB);
            verificarTenant(contexto, tenantA, idOrganizacao, bancoA, "Marcador A", central, empresarial, txEmpresarial);
            verificarTenant(contexto, tenantB, idOrganizacao, bancoB, "Marcador B", central, empresarial, txEmpresarial);

            String emailComum = ambiente("DPT_IT_PILOTO_JPA_EMAIL_COMUM");
            leitura(txCentral).executeWithoutResult(status -> assertThat(
                    contexto.getBean(UsuarioPlataformaRepository.class).findByEmailIgnoreCase(emailComum)
                            .orElseThrow().getId()).isEqualTo(Long.parseLong(ambiente("DPT_IT_PILOTO_JPA_USUARIO_CENTRAL"))));
            verificarUsuarioEmpresarial(contexto, txEmpresarial, tenantA, emailComum, "A");
            verificarUsuarioEmpresarial(contexto, txEmpresarial, tenantB, emailComum, "B");
            emRequisicao(contexto, null, () ->
                    assertThatThrownBy(() -> contexto.getBean(OrganizacaoRepository.class)
                            .findById(idOrganizacao))
                            .satisfies(falha -> {
                                Throwable causa = NestedExceptionUtils.getMostSpecificCause(falha);
                                assertThat(causa instanceof ValidacaoException
                                        && "Tenant nao informado.".equals(causa.getMessage())).isTrue();
                            }));

            var gerenciador = contexto.getBean(GerenciadorPoolsTenant.class);
            GerenciadorPoolsTenantMySqlFixture.aguardarEncerramento(gerenciador);
        } catch (RuntimeException falha) {
            // Exceções de bootstrap e de JDBC podem carregar parâmetros de conexão.
            throw new AssertionError("Falha no ensaio JPA isolado: "
                    + falha.getClass().getSimpleName());
        }
    }

    private static void verificarUsuarioEmpresarial(AnnotationConfigWebApplicationContext contexto,
            JpaTransactionManager transacao, long tenant, String email, String sufixo) {
        emRequisicao(contexto, tenant, () -> leitura(transacao).executeWithoutResult(status -> {
            var usuario = contexto.getBean(com.empresa.erp.domain.usuario.repository.UsuarioRepository.class)
                    .findByEmailIgnoreCase(email);
            assertThat(usuario).isNotNull();
            assertThat(usuario.getId()).isEqualTo(Long.parseLong(ambiente("DPT_IT_PILOTO_JPA_USUARIO_" + sufixo)));
        }));
    }

    private static void verificarCentral(AnnotationConfigWebApplicationContext contexto,
            String banco, EntityManagerFactory central, EntityManagerFactory empresarial,
            JpaTransactionManager gerenciador, long tenantA, long tenantB, String bancoA, String bancoB) {
        leitura(gerenciador).executeWithoutResult(status -> {
            verificarBanco(central, empresarial, banco);
            verificarDecisaoAtivacao(central, tenantA);
            verificarDecisaoAtivacao(central, tenantB);
            var catalogo = contexto.getBean(LocalizacaoBancoTenantPlataformaRepository.class);
            verificarLocalizacao(catalogo.findConnectionMetadataByTenantId(tenantA), bancoA, REFERENCIA_A);
            verificarLocalizacao(catalogo.findConnectionMetadataByTenantId(tenantB), bancoB, REFERENCIA_B);
            contexto.getBean(UsuarioPlataformaRepository.class).findByEmailIgnoreCase("ausente-jpa@example.invalid");
        });

        var flyway = Flyway.configure()
                .dataSource(gerenciador.getDataSource())
                .locations("classpath:db/migration-platform")
                .schemas(banco)
                .defaultSchema(banco)
                .createSchemas(false)
                .cleanDisabled(true)
                .ignoreMigrationPatterns(new String[0])
                .load();
        flyway.validate();
        assertThat(flyway.info().all()).isNotEmpty()
                .allMatch(migration -> migration.getState() == MigrationState.SUCCESS);
    }

    private static String bancoOnboarding(String variavel) {
        String banco = ambiente(variavel);
        if (!banco.matches("erpdptonboard[a-z0-9_]{1,50}")) {
            throw new IllegalArgumentException("Schema empresarial de onboarding da fixture invalido.");
        }
        return banco;
    }

    private static long tenantAtivado(String variavel) {
        long id = Long.parseLong(ambiente(variavel));
        if (id <= 0) {
            throw new IllegalArgumentException("Identificador de tenant da fixture invalido.");
        }
        return id;
    }

    private static void verificarDecisaoAtivacao(EntityManagerFactory central, long tenant) {
        var em = EntityManagerFactoryUtils.getTransactionalEntityManager(central);
        assertThat(em).isNotNull();
        Object quantidade = em.createNativeQuery("""
                SELECT COUNT(*)
                FROM tenant_ativacao ativacao
                JOIN tenant ON tenant.id = ativacao.tenant_id
                    AND tenant.localizacao_banco_tenant_id = ativacao.localizacao_id
                JOIN tenant_provisionamento_operacao operacao ON operacao.id = ativacao.operacao_id
                JOIN tenant_provisionamento_evento evento ON evento.operacao_id = operacao.id
                    AND evento.geracao_execucao = ativacao.geracao_provisionamento AND evento.tipo_evento = 'CONCLUIDA'
                WHERE tenant.id = :id AND tenant.estado_ciclo_vida = 'ATIVO' AND tenant.acesso_habilitado = TRUE
                    AND operacao.estado = 'CONCLUIDA' AND evento.resultado = 'CONFIRMADO'
                """).setParameter("id", tenant).getSingleResult();
        assertThat(((Number) quantidade).longValue()).isEqualTo(1L);
    }

    private static void verificarLocalizacao(Optional<MetadadosConexaoTenant> metadados,
            String banco, String referencia) {
        var localizacao = metadados.orElseThrow();
        assertThat(localizacao.nomeBanco().valor().equals(banco)
                && localizacao.referenciaSegredo().equals(referencia)).isTrue();
    }

    private static void verificarTenant(AnnotationConfigWebApplicationContext contexto, long id, long idOrganizacao,
            String banco, String marcador, EntityManagerFactory central,
            EntityManagerFactory empresarial, JpaTransactionManager gerenciador) {
        emRequisicao(contexto, id, () -> leitura(gerenciador).executeWithoutResult(status -> {
            verificarBanco(empresarial, central, banco);
            var repositorio = contexto.getBean(OrganizacaoRepository.class);
            assertThat(repositorio.findById(idOrganizacao).orElseThrow().getNome())
                    .isEqualTo(marcador);
            assertThat(repositorio.existsById(idOrganizacao)).isTrue();
        }));
    }

    private static void verificarBanco(EntityManagerFactory esperada,
            EntityManagerFactory outra, String banco) {
        assertThat(TransactionSynchronizationManager.hasResource(esperada)).isTrue();
        assertThat(TransactionSynchronizationManager.hasResource(outra)).isFalse();
        EntityManager entityManager = EntityManagerFactoryUtils.getTransactionalEntityManager(esperada);
        assertThat(entityManager).isNotNull();
        Object[] identidade = (Object[]) entityManager.createNativeQuery(
                "SELECT DATABASE(), @@server_uuid").getSingleResult();
        assertThat(identidade[0]).isEqualTo(banco);
        assertThat(identidade[1]).isEqualTo(UUID);
    }

    private static TransactionTemplate leitura(JpaTransactionManager gerenciador) {
        var template = new TransactionTemplate(gerenciador);
        template.setReadOnly(true);
        template.setTimeout(15);
        return template;
    }

    private static void emRequisicao(AnnotationConfigWebApplicationContext contexto,
            Long tenant, Runnable operacao) {
        var atributos = new ServletRequestAttributes(new MockHttpServletRequest(contexto.getServletContext()));
        RequestContextHolder.setRequestAttributes(atributos);
        try {
            if (tenant != null) {
                contexto.getBean(ContextoTenant.class).definir(tenant);
            }
            operacao.run();
        } finally {
            try {
                atributos.requestCompleted();
            } finally {
                RequestContextHolder.resetRequestAttributes();
            }
        }
    }

    private static Map<String, Object> propriedades(String banco) {
        String central = "app.datasource.plataforma.";
        String pools = "app.tenant.pools.";
        String parametros = pools + "parametros-pool.";
        String jdbc = central + "hikari.data-source-properties";
        String truststore = ambiente("DPT_IT_TRUSTSTORE_URI");
        String senhaTruststore = ambiente("DPT_IT_TRUSTSTORE_SENHA");
        return Map.ofEntries(
                Map.entry(central + "url", "jdbc:mysql://" + HOST + ":63265/" + banco),
                Map.entry(central + "username", ambiente("DPT_IT_JPA_CENTRAL_USUARIO")),
                Map.entry(central + "password", ambiente("DPT_IT_JPA_CENTRAL_SENHA")),
                Map.entry(central + "hikari.maximum-pool-size", "2"),
                Map.entry(central + "hikari.minimum-idle", "0"),
                Map.entry(central + "hikari.connection-timeout", "5000"),
                Map.entry(jdbc + "[sslMode]", "VERIFY_IDENTITY"),
                Map.entry(jdbc + "[tlsVersions]", "TLSv1.2,TLSv1.3"),
                Map.entry(jdbc + "[connectTimeout]", "2000"),
                Map.entry(jdbc + "[socketTimeout]", "3000"),
                Map.entry(jdbc + "[trustCertificateKeyStoreUrl]", truststore),
                Map.entry(jdbc + "[trustCertificateKeyStoreType]", "PKCS12"),
                Map.entry(jdbc + "[trustCertificateKeyStorePassword]", senhaTruststore),
                Map.entry(jdbc + "[fallbackToSystemTrustStore]", "false"),
                Map.entry("app.tenant.destinos.ambiente", "DESENVOLVIMENTO"),
                Map.entry("app.tenant.destinos.loopback-autorizado", "true"),
                Map.entry("app.tenant.destinos.destinos-por-servidor.1.hostname", HOST),
                Map.entry("app.tenant.destinos.destinos-por-servidor.1.porta", "63265"),
                Map.entry("app.tenant.destinos.destinos-por-servidor.1.enderecos-autorizados[0]", "127.0.0.1"),
                Map.entry(pools + "limite-conexoes-instancia", "3"),
                Map.entry(pools + "limite-conexoes-servidor", "3"),
                Map.entry(pools + "limite-conexoes-por-tenant", "2"),
                Map.entry(pools + "limite-quantidade-pools", "4"),
                Map.entry(pools + "limite-criacoes-simultaneas", "2"),
                Map.entry(pools + "limite-encerramentos-simultaneos", "1"),
                Map.entry(pools + "intervalo-verificacao-pools-ociosos", "20ms"),
                Map.entry(pools + "retencao-pool-ocioso", "10m"),
                Map.entry(pools + "prazo-drenagem", "10s"),
                Map.entry(pools + "prazo-encerramento", "15s"),
                Map.entry(parametros + "tamanho-maximo-pool", "1"),
                Map.entry(parametros + "minimum-idle", "0"),
                Map.entry(parametros + "connection-timeout-ms", "5000"),
                Map.entry(parametros + "validation-timeout-ms", "2000"),
                Map.entry(parametros + "idle-timeout-ms", "0"),
                Map.entry(parametros + "max-lifetime-ms", "300000"),
                Map.entry(parametros + "keepalive-time-ms", "0"),
                Map.entry(parametros + "initialization-fail-timeout-ms", "3000"),
                Map.entry(parametros + "timeout-conexao-jdbc-ms", "2000"),
                Map.entry(parametros + "timeout-socket-jdbc-ms", "3000"),
                Map.entry(parametros + "versoes-tls[0]", "TLSv1.2"),
                Map.entry(parametros + "versoes-tls[1]", "TLSv1.3"),
                Map.entry(parametros + "truststore-uri", truststore),
                Map.entry(parametros + "truststore-tipo", "PKCS12"),
                Map.entry(parametros + "truststore-senha", senhaTruststore)
        );
    }

    private static String ambiente(String nome) {
        String valor = System.getenv(nome);
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException("Parâmetro opt-in ausente: " + nome);
        }
        return valor;
    }

    @EnableConfigurationProperties
    static class InfraestruturaJpa {

        @Bean
        EntityManagerFactoryBuilder entityManagerFactoryBuilder() {
            return new EntityManagerFactoryBuilder(new HibernateJpaVendorAdapter(), fonte -> Map.of(
                    "hibernate.physical_naming_strategy", PhysicalNamingStrategySnakeCaseImpl.class.getName(),
                    "hibernate.implicit_naming_strategy", ImplicitNamingStrategyJpaCompliantImpl.class.getName()
            ), null);
        }

        @Bean
        ResolvedorCredencialBancoTenantPort resolvedorCredencialBancoTenant() {
            var a = GerenciadorPoolsTenantMySqlFixture.credencial(
                    GerenciadorPoolsTenantMySqlFixture.USUARIO_A, "DPT_IT_SCHEMA_A_SENHA", "a-v1");
            var b = GerenciadorPoolsTenantMySqlFixture.credencial(
                    GerenciadorPoolsTenantMySqlFixture.USUARIO_B, "DPT_IT_SCHEMA_B_SENHA", "b-v1");
            var credenciais = Map.of(REFERENCIA_A, a, REFERENCIA_B, b);
            return new ResolvedorCredencialBancoTenantPort() {
                @Override
                public Optional<CredencialBancoTenant> resolver(String referencia) {
                    return Optional.ofNullable(credenciais.get(referencia));
                }

                @Override
                public boolean confirmarAutorizacao(String referencia, String versao) {
                    return resolver(referencia).map(CredencialBancoTenant::identificadorVersao)
                            .filter(versao::equals).isPresent();
                }
            };
        }
    }
}
