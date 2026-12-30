package com.empresa.erp.core.persistencia.tenant.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.hibernate.cfg.CacheSettings;
import org.hibernate.cfg.JdbcSettings;
import org.hibernate.cfg.MappingSettings;
import org.hibernate.cfg.MultiTenancySettings;
import org.hibernate.cfg.SchemaToolingSettings;
import org.hibernate.dialect.DatabaseVersion;
import org.hibernate.dialect.MySQLDialect;
import org.hibernate.engine.jdbc.connections.spi.MultiTenantConnectionProvider;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.RuntimeBeanReference;
import org.springframework.boot.hibernate.autoconfigure.HibernateProperties;
import org.springframework.boot.hibernate.autoconfigure.HibernateSettings;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean;
import org.springframework.data.repository.config.BootstrapMode;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

import com.empresa.erp.core.persistencia.plataforma.config.PersistenciaPlataformaConfig;
import com.empresa.erp.core.tenant.conexao.ProvedorConexaoTenant;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.core.tenant.contexto.ResolvedorIdentificadorTenant;

import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.repository.UsuarioIdentidadeExternaTenantRepository;
import com.empresa.erp.domain.plataforma.acesso.usuarioIdentidadeExterna.repository.UsuarioIdentidadeExternaPlataformaRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

/**
 * Verifica a unidade empresarial em um contexto Spring mínimo, sem JDBC.
 */
@org.junit.jupiter.api.Tag("integracao-interna")
class PersistenciaTenantConfigTest {

    private static final String FABRICA_TENANT = "tenantEntityManagerFactory";
    private static final String TRANSACAO_TENANT = "tenantTransactionManager";

    private final ProvedorConexaoTenant provedor = mock(ProvedorConexaoTenant.class);

    @Test
    void inicializaAFabricaEmpresarialSemTentarAdquirirConexoes()
            throws SQLException {
        contextoSemJdbc().run(contexto -> {
            assertThat(contexto).hasNotFailed();
            assertThat(contexto).doesNotHaveBean(DataSource.class);
            assertThat(contexto).doesNotHaveBean(ProvedorConexaoTenant.class)
                    .doesNotHaveBean(ResolvedorIdentificadorTenant.class);

            EntityManagerFactory fabrica =
                    contexto.getBean(FABRICA_TENANT, EntityManagerFactory.class);
            LocalContainerEntityManagerFactoryBean definicao = contexto.getBean(
                    "&" + FABRICA_TENANT,
                    LocalContainerEntityManagerFactoryBean.class
            );
            SessionFactoryImplementor hibernate =
                    fabrica.unwrap(SessionFactoryImplementor.class);

            assertThat(fabrica.isOpen()).isTrue();
            assertThat(definicao.getPersistenceUnitInfo().getPersistenceUnitName())
                    .isEqualTo("tenant");
            assertThat(definicao.getDataSource()).isNull();
            assertThat(definicao.getPersistenceUnitInfo().getJtaDataSource())
                    .isNull();
            assertThat(definicao.getPersistenceUnitInfo().getManagedClassNames())
                    .containsExactlyInAnyOrderElementsOf(
                            TiposPersistenciaTenant.obter().getManagedClassNames()
                    );

            var dialeto = hibernate.getJdbcServices().getDialect();
            assertThat(dialeto).isInstanceOf(MySQLDialect.class);
            DatabaseVersion versao = dialeto.getVersion();
            assertThat(versao.getMajor()).isEqualTo(8);
            assertThat(versao.getMinor()).isZero();

            
            var resolvedor = hibernate.getSessionFactoryOptions().getCurrentTenantIdentifierResolver();
            assertThat(hibernate.getServiceRegistry()
                    .getService(MultiTenantConnectionProvider.class))
                    .isSameAs(provedor);
            assertThat(hibernate.getSessionFactoryOptions()
                    .getCurrentTenantIdentifierResolver())
                    .isInstanceOf(ResolvedorIdentificadorTenant.class);

            Map<String, Object> nomenclaturaBoot = new HibernateProperties()
                    .determineHibernateProperties(Map.of(), new HibernateSettings());
            assertThat(definicao.getJpaPropertyMap())
                    .containsEntry(
                            MappingSettings.IMPLICIT_NAMING_STRATEGY,
                            nomenclaturaBoot.get(MappingSettings.IMPLICIT_NAMING_STRATEGY)
                    )
                    .containsEntry(
                            MappingSettings.PHYSICAL_NAMING_STRATEGY,
                            nomenclaturaBoot.get(MappingSettings.PHYSICAL_NAMING_STRATEGY)
                    )
                    .containsEntry(JdbcSettings.JAKARTA_HBM2DDL_DB_MAJOR_VERSION, 8)
                    .containsEntry(JdbcSettings.JAKARTA_HBM2DDL_DB_MINOR_VERSION, 0)
                    .containsEntry(JdbcSettings.ALLOW_METADATA_ON_BOOT, false)
                    .containsEntry(
                            MultiTenancySettings.MULTI_TENANT_CONNECTION_PROVIDER,
                            provedor
                    )
                    .containsEntry(
                            MultiTenancySettings.MULTI_TENANT_IDENTIFIER_RESOLVER,
                            resolvedor
                    )
                    .containsEntry(SchemaToolingSettings.HBM2DDL_AUTO, "none")
                    .containsEntry(
                            SchemaToolingSettings.JAKARTA_HBM2DDL_DATABASE_ACTION,
                            "none"
                    )
                    .containsEntry(
                            SchemaToolingSettings.JAKARTA_HBM2DDL_SCRIPTS_ACTION,
                            "none"
                    )
                    .containsEntry(CacheSettings.USE_SECOND_LEVEL_CACHE, false)
                    .containsEntry(CacheSettings.USE_QUERY_CACHE, false);

            assertThat(hibernate.getSessionFactoryOptions()
                    .isSecondLevelCacheEnabled()).isFalse();
            assertThat(hibernate.getSessionFactoryOptions()
                    .isQueryCacheEnabled()).isFalse();
        });
    }

    @Test
    void registraApenasOsRepositoriosEmpresariaisComVinculosLazy()
            throws SQLException {
        EnableJpaRepositories empresarial = PersistenciaTenantConfig.class
                .getAnnotation(EnableJpaRepositories.class);
        EnableJpaRepositories central = PersistenciaPlataformaConfig.class
                .getAnnotation(EnableJpaRepositories.class);

        assertThat(empresarial.bootstrapMode()).isEqualTo(BootstrapMode.LAZY);
        assertThat(empresarial.basePackages())
                .contains(UsuarioIdentidadeExternaTenantRepository.class.getPackageName());
        assertThat(central.basePackages()).anyMatch(pacote ->
                UsuarioIdentidadeExternaPlataformaRepository.class.getPackageName().startsWith(pacote + ".")
        );
        for (String pacote : empresarial.basePackages()) {
            assertThat(central.basePackages()).noneMatch(outro ->
                    pacote.equals(outro)
                            || pacote.startsWith(outro + ".")
                            || outro.startsWith(pacote + ".")
            );
        }

        contextoSemJdbc().run(contexto -> {
            assertThat(contexto).hasNotFailed();

            EntityManagerFactory fabrica =
                    contexto.getBean(FABRICA_TENANT, EntityManagerFactory.class);
            JpaTransactionManager transacoes =
                    contexto.getBean(TRANSACAO_TENANT, JpaTransactionManager.class);
            assertThat(transacoes.getEntityManagerFactory()).isSameAs(fabrica);
            assertThat(transacoes.getDataSource()).isNull();
            assertThat(contexto).doesNotHaveBean(central.entityManagerFactoryRef());
            assertThat(contexto).doesNotHaveBean(central.transactionManagerRef());

            var beans = contexto.getBeanFactory();
            List<String> repositorios = Arrays.stream(beans.getBeanDefinitionNames())
                    .filter(nome -> JpaRepositoryFactoryBean.class.getName().equals(
                            beans.getBeanDefinition(nome).getBeanClassName()
                    ))
                    .toList();

            assertThat(repositorios).containsExactlyInAnyOrder(
                    "atribuicaoAbrangenciaRepository",
                    "concessaoAbrangenciaRepository",
                    "conviteOrganizacaoRepository",
                    "empresaRepository",
                    "estabelecimentoRepository",
                    "marcaRepository",
                    "movimentoEstoqueRepository",
                    "organizacaoRepository",
                    "paisRepository",
                    "paisTipoDocumentoFiscalRepository",
                    "perfilPermissaoRepository",
                    "perfilRepository",
                    "permissaoAbrangenciaRepository",
                    "permissaoRepository",
                    "produtoRepository",
                    "produtoSequenciaRepository",
                    "unidadeMedidaRepository",
                    "usuarioEmpresaRepository",
                    "usuarioEstabelecimentoRepository",
                    "usuarioIdentidadeExternaTenantRepository",
                    "usuarioLoginTentativaRepository",
                    "usuarioOrganizacaoRepository",
                    "usuarioPerfilRepository",
                    "usuarioRepository",
                    "usuarioSessaoRepository"
            );

            assertThat(beans.containsBeanDefinition("usuarioIdentidadeExternaPlataformaRepository"))
                    .isFalse();

            for (String nome : repositorios) {
                var definicao = beans.getBeanDefinition(nome);
                assertThat(definicao.isLazyInit()).as(nome).isTrue();
                assertThat(beans.containsSingleton(nome)).as(nome).isFalse();
                assertThat(definicao.getPropertyValues().get("transactionManager"))
                        .as(nome)
                        .isEqualTo(TRANSACAO_TENANT);

                Object referencia =
                        definicao.getPropertyValues().get("entityManager");
                assertThat(referencia).as(nome).isInstanceOf(RuntimeBeanReference.class);
                String nomeEntityManager =
                        ((RuntimeBeanReference) referencia).getBeanName();
                EntityManager entityManager =
                        contexto.getBean(nomeEntityManager, EntityManager.class);
                assertThat(entityManager.getEntityManagerFactory())
                        .as(nome)
                        .isSameAs(fabrica);
            }
        });
    }

    private ApplicationContextRunner contextoSemJdbc() {
        return new ApplicationContextRunner()
                .withBean(ContextoTenant.class, ContextoTenant::new)
                .withBean("provedorConexaoPersistenciaTenant", Supplier.class, () -> () -> provedor)
                .withUserConfiguration(PersistenciaTenantConfig.class);
    }

    @AfterEach
    void verificarAusenciaDeAquisicaoAteOFechamento() {
        verifyNoInteractions(provedor);
    }
}
