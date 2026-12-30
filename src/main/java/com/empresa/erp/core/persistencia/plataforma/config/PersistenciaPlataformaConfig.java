package com.empresa.erp.core.persistencia.plataforma.config;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.jpa.EntityManagerFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.transaction.PlatformTransactionManager;

import com.empresa.erp.core.tenant.conexao.IdentidadesPlataforma;
import com.empresa.erp.domain.acesso.permissao.model.PermissaoModel;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.model.UsuarioLoginTentativaModel;
import com.empresa.erp.domain.acesso.usuarioSessao.model.UsuarioSessaoModel;
import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.plataforma.acesso.perfil.model.PerfilPlataformaModel;
import com.empresa.erp.domain.plataforma.acesso.perfilPermissao.model.PerfilPlataformaPermissaoModel;
import com.empresa.erp.domain.plataforma.acesso.usuarioPerfil.model.UsuarioPerfilPlataformaModel;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.model.LocalizacaoBancoTenantModel;
import com.empresa.erp.domain.plataforma.servidorBanco.model.ServidorBancoModel;
import com.empresa.erp.domain.plataforma.tenant.model.EventoProvisionamentoTenantModel;
import com.empresa.erp.domain.plataforma.tenant.model.TenantAtivacaoModel;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel;
import com.empresa.erp.domain.plataforma.tenant.model.TenantModel;
import com.empresa.erp.domain.plataforma.tenant.service.AdocaoGuardaTenantService;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.zaxxer.hikari.HikariDataSource;

import jakarta.persistence.EntityManagerFactory;

/**
 * Configura a unidade de persistência central da plataforma.
 *
 * <p>A unidade utiliza propriedades de conexão próprias, entidades
 * explicitamente selecionadas e seu próprio gerenciador de transações.</p>
 */
@Configuration(proxyBeanMethods = false)
@Import(AdocaoGuardaTenantService.class)
@EnableJpaRepositories(
        basePackages = {
                "com.empresa.erp.domain.plataforma.acesso",
                "com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository",
                "com.empresa.erp.domain.plataforma.servidorBanco.repository",
                "com.empresa.erp.domain.plataforma.tenant.repository",
                "com.empresa.erp.domain.plataforma.usuario.repository"
        },
        entityManagerFactoryRef = "plataformaEntityManagerFactory",
        transactionManagerRef = "plataformaTransactionManager"
)
public class PersistenciaPlataformaConfig {

    /**
     * Carrega as propriedades próprias da conexão central.
     *
     * @return Propriedades externas da conexão da plataforma.
     */
    @Bean(name = "plataformaDataSourceProperties")
    @ConfigurationProperties("app.datasource.plataforma")
    public DataSourceProperties plataformaDataSourceProperties() {
        return new DataSourceProperties();
    }

    /**
     * Cria a fonte de dados central da plataforma.
     *
     * @param propriedades - Propriedades dedicadas da conexão central.
     * @return Fonte de dados Hikari da plataforma.
     * @throws IllegalStateException Se URL, usuário ou senha não estiverem
     *         configurados no ambiente.
     */
    @Bean(name = "plataformaDataSource")
    @ConfigurationProperties("app.datasource.plataforma.hikari")
    public HikariDataSource plataformaDataSource(
            @Qualifier("plataformaDataSourceProperties")
            DataSourceProperties propriedades
    ) {
        if (propriedades.getUrl() == null
                || propriedades.getUrl().isBlank()
                || propriedades.getUsername() == null
                || propriedades.getUsername().isBlank()
                || propriedades.getPassword() == null
                || propriedades.getPassword().isBlank()) {
            throw new IllegalStateException(
                    "A conexão central da plataforma não está configurada."
            );
        }

        return propriedades
                .initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
    }

    @Bean
    IdentidadesPlataforma identidadesPlataforma(
            @Qualifier("plataformaDataSource") HikariDataSource runtime, Environment ambiente) {
        return new IdentidadesPlataforma(runtime, ambiente);
    }

    /**
     * Cria a fábrica JPA central com o conjunto exato de tipos aprovados.
     *
     * @param builder - Builder JPA configurado pelo Spring Boot.
     * @param identidades - Seleção da identidade central por finalidade.
     * @return Fábrica de entidades exclusiva da plataforma.
     */
    @Bean(name = "plataformaEntityManagerFactory")
    public LocalContainerEntityManagerFactoryBean
            plataformaEntityManagerFactory(
                    EntityManagerFactoryBuilder builder,
                    IdentidadesPlataforma identidades
            ) {
        PersistenceManagedTypes tiposGerenciados =
                PersistenceManagedTypes.of(
                        List.of(
                                TenantModel.class.getName(),
                                OperacaoProvisionamentoTenantModel.class.getName(),
                                EventoProvisionamentoTenantModel.class.getName(),
                                TenantAtivacaoModel.class.getName(),
                                ServidorBancoModel.class.getName(),
                                LocalizacaoBancoTenantModel.class.getName(),
                                UsuarioModel.class.getName(),
                                UsuarioIdentidadeExternaModel.class.getName(),
                                UsuarioSessaoModel.class.getName(),
                                UsuarioLoginTentativaModel.class.getName(),
                                PermissaoModel.class.getName(),
                                PerfilPlataformaModel.class.getName(),
                                PerfilPlataformaPermissaoModel.class.getName(),
                                UsuarioPerfilPlataformaModel.class.getName(),
                                AuditoriaModel.class.getName()
                        ),
                        List.of()
                );

        return builder
                .dataSource(identidades.fonteJpa())
                .managedTypes(tiposGerenciados)
                .persistenceUnit("plataforma")
                .properties(Map.of(
                        "hibernate.hbm2ddl.auto",
                        "validate"
                ))
                .build();
    }

    /**
     * Cria o gerenciador de transações vinculado à fábrica central.
     *
     * @param plataformaEntityManagerFactory - Fábrica JPA central qualificada.
     * @return Gerenciador de transações da plataforma.
     */
    @Bean(name = "plataformaTransactionManager")
    public PlatformTransactionManager plataformaTransactionManager(
            @Qualifier("plataformaEntityManagerFactory")
            EntityManagerFactory plataformaEntityManagerFactory
    ) {
        return new JpaTransactionManager(
                plataformaEntityManagerFactory
        );
    }
}
