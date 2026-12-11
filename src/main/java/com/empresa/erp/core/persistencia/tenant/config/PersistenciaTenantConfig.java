package com.empresa.erp.core.persistencia.tenant.config;

import java.util.Map;
import java.util.function.Supplier;

import org.hibernate.cfg.CacheSettings;
import org.hibernate.cfg.JdbcSettings;
import org.hibernate.cfg.MultiTenancySettings;
import org.hibernate.cfg.SchemaToolingSettings;
import org.hibernate.dialect.MySQLDialect;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.hibernate.autoconfigure.HibernateProperties;
import org.springframework.boot.hibernate.autoconfigure.HibernateSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.repository.config.BootstrapMode;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import com.empresa.erp.core.tenant.conexao.ProvedorConexaoTenant;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.core.tenant.contexto.ResolvedorIdentificadorTenant;

import jakarta.persistence.EntityManagerFactory;

/**
 * Define a unidade de persistência empresarial para importação explícita.
 *
 * <p>A fábrica inicializa sem banco padrão. Cada banco empresarial é
 * validado pelo gerenciador de pools antes de receber conexões da unidade.</p>
 */
@EnableJpaRepositories(
        basePackages = {
                "com.empresa.erp.domain.acesso.abrangencia.repository",
                "com.empresa.erp.domain.acesso.perfil.repository",
                "com.empresa.erp.domain.acesso.perfilPermissao.repository",
                "com.empresa.erp.domain.acesso.permissao.repository",
                "com.empresa.erp.domain.acesso.usuarioEmpresa.repository",
                "com.empresa.erp.domain.acesso.usuarioEstabelecimento.repository",
                "com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.repository",
                "com.empresa.erp.domain.acesso.usuarioLoginTentativa.repository",
                "com.empresa.erp.domain.acesso.usuarioOrganizacao.repository",
                "com.empresa.erp.domain.acesso.usuarioPerfil.repository",
                "com.empresa.erp.domain.acesso.usuarioSessao.repository",
                "com.empresa.erp.domain.cadastro.marca.repository",
                "com.empresa.erp.domain.cadastro.produto.repository",
                "com.empresa.erp.domain.cadastro.unidademedida.repository",
                "com.empresa.erp.domain.configuracao.empresa.repository",
                "com.empresa.erp.domain.configuracao.estabelecimento.repository",
                "com.empresa.erp.domain.configuracao.pais.repository",
                "com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.repository",
                "com.empresa.erp.domain.estoque.repository",
                "com.empresa.erp.domain.organizacao.repository",
                "com.empresa.erp.domain.plataforma.organizacao.convite.repository",
                "com.empresa.erp.domain.usuario.repository"
        },
        entityManagerFactoryRef = "tenantEntityManagerFactory",
        transactionManagerRef = "tenantTransactionManager",
        bootstrapMode = BootstrapMode.LAZY
)
public class PersistenciaTenantConfig {

    /**
     * Cria a fábrica com os tipos JPA empresariais e o acesso por tenant.
     *
     * @param provedorConexao - Fábrica do provedor exclusivo de conexões empresariais.
     * @param contextoTenant - Contexto empresarial da operação.
     * @return Fábrica de entidades exclusiva da persistência empresarial.
     */
    @Bean(name = "tenantEntityManagerFactory")
    public LocalContainerEntityManagerFactoryBean tenantEntityManagerFactory(
            @Qualifier("provedorConexaoPersistenciaTenant") Supplier<ProvedorConexaoTenant> provedorConexao,
            ContextoTenant contextoTenant
    ) {
        Map<String, Object> propriedades = new HibernateProperties()
                .determineHibernateProperties(Map.of(), new HibernateSettings());

        // O Hibernate procura esses SPI no BeanContainer quando não são configurados.
        // Instâncias locais impedem que essa descoberta alcance a fábrica central.
        propriedades.put(JdbcSettings.DIALECT, MySQLDialect.class.getName());
        propriedades.put(JdbcSettings.JAKARTA_HBM2DDL_DB_MAJOR_VERSION, 8);
        propriedades.put(JdbcSettings.JAKARTA_HBM2DDL_DB_MINOR_VERSION, 0);
        propriedades.put(JdbcSettings.ALLOW_METADATA_ON_BOOT, false);
        propriedades.put(
                MultiTenancySettings.MULTI_TENANT_CONNECTION_PROVIDER,
                provedorConexao.get()
        );
        propriedades.put(
                MultiTenancySettings.MULTI_TENANT_IDENTIFIER_RESOLVER,
                new ResolvedorIdentificadorTenant(contextoTenant)
        );
        propriedades.put(SchemaToolingSettings.HBM2DDL_AUTO, "none");
        propriedades.put(
                SchemaToolingSettings.JAKARTA_HBM2DDL_DATABASE_ACTION,
                "none"
        );
        propriedades.put(
                SchemaToolingSettings.JAKARTA_HBM2DDL_SCRIPTS_ACTION,
                "none"
        );
        propriedades.put(CacheSettings.USE_SECOND_LEVEL_CACHE, false);
        propriedades.put(CacheSettings.USE_QUERY_CACHE, false);

        LocalContainerEntityManagerFactoryBean fabrica =
                new LocalContainerEntityManagerFactoryBean();
        fabrica.setPersistenceUnitName("tenant");
        fabrica.setManagedTypes(TiposPersistenciaTenant.obter());
        fabrica.setMappingResources(TiposPersistenciaTenant.MAPEAMENTO_REVISOES_ACESSO);
        fabrica.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        fabrica.setJpaPropertyMap(propriedades);
        return fabrica;
    }

    /**
     * Cria o gerenciador de transações da unidade empresarial.
     *
     * @param tenantEntityManagerFactory - Fábrica JPA empresarial qualificada.
     * @return Gerenciador de transações vinculado à unidade empresarial.
     */
    @Bean(name = "tenantTransactionManager")
    public JpaTransactionManager tenantTransactionManager(
            @Qualifier("tenantEntityManagerFactory")
            EntityManagerFactory tenantEntityManagerFactory
    ) {
        return new JpaTransactionManager(tenantEntityManagerFactory);
    }
}
