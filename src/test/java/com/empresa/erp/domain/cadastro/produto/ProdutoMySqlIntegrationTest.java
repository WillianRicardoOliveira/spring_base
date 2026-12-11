package com.empresa.erp.domain.cadastro.produto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.cadastro.produto.record.ProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.AtualizaProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoRepository;
import com.empresa.erp.domain.cadastro.produto.service.ProdutoService;
import com.empresa.erp.domain.cadastro.produto.service.ProdutoSequenciaService;
import com.empresa.erp.domain.cadastro.unidademedida.repository.UnidadeMedidaRepository;
import com.empresa.erp.domain.cadastro.unidademedida.service.UnidadeMedidaService;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

import jakarta.persistence.EntityManagerFactory;

/**
 * Integração opt-in em MySQL descartável previamente migrado até V0006.
 * Não utiliza as configurações de conexão da aplicação nem executa migrações.
 */
@EnabledIfSystemProperty(named = "produto.mysql.url", matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/produto_test_[a-zA-Z0-9_]+(?:\\?.*)?")
class ProdutoMySqlIntegrationTest {
    private static final ThreadLocal<Long> ORGANIZACAO = new ThreadLocal<>();
    private static AnnotationConfigApplicationContext contexto;
    private static ProdutoService service;
    private static JdbcTemplate jdbc;
    private static TransactionTemplate transacao;
    private Long idOrganizacao;

    @Configuration
    @EnableTransactionManagement
    @EnableJpaAuditing
    @EnableJpaRepositories(basePackageClasses = {
            ProdutoRepository.class,
            OrganizacaoRepository.class,
            UnidadeMedidaRepository.class
    })
    @Import({
            ProdutoService.class,
            ProdutoSequenciaService.class,
            UnidadeMedidaService.class
    })
    static class Config {
        @Bean DataSource dataSource() {
            var datasource = new DriverManagerDataSource();
            datasource.setDriverClassName("com.mysql.cj.jdbc.Driver");
            datasource.setUrl(System.getProperty("produto.mysql.url"));
            datasource.setUsername(System.getProperty("produto.mysql.user", "root"));
            datasource.setPassword(System.getProperty("produto.mysql.password", ""));
            return datasource;
        }

        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource datasource) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(datasource);
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setPackagesToScan("com.empresa.erp.domain");
            // Reproduz a estratégia de nomes aplicada pelo Spring Boot.
            factory.setJpaPropertyMap(Map.of(
                    "hibernate.hbm2ddl.auto", "none",
                    "hibernate.physical_naming_strategy",
                    "org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl"));
            return factory;
        }

        @Bean({"transactionManager", "tenantTransactionManager"}) PlatformTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }

        @Bean ContextoOrganizacao contextoOrganizacao() {
            var contexto = mock(ContextoOrganizacao.class);
            when(contexto.getIdOrganizacao()).thenAnswer(invocation -> ORGANIZACAO.get());
            return contexto;
        }

        @Bean UsuarioLogadoService usuarioLogadoService() {
            var usuario = mock(UsuarioLogadoService.class);
            when(usuario.getId()).thenReturn(1L);
            return usuario;
        }

        @Bean AuditorAware<Long> auditorAware() { return () -> Optional.of(1L); }
    }

    @BeforeAll
    static void iniciarContextoIsolado() {
        contexto = new AnnotationConfigApplicationContext(Config.class);
        service = contexto.getBean(ProdutoService.class);
        jdbc = new JdbcTemplate(contexto.getBean(DataSource.class));
        transacao = new TransactionTemplate(contexto.getBean(PlatformTransactionManager.class));
    }

    @AfterAll
    static void fecharContexto() {
        if (contexto != null) contexto.close();
        ORGANIZACAO.remove();
    }

    @BeforeEach
    void criarOrganizacao() {
        idOrganizacao = novaOrganizacao();
        ORGANIZACAO.set(idOrganizacao);
    }

    /**
     * Prepara organização e catálogo somente na fixture do banco descartável.
     * Não representa implementação do provisionamento da aplicação.
     */
    private Long novaOrganizacao() {
        String nome = "Produto teste " + UUID.randomUUID();
        jdbc.update("INSERT INTO organizacao (nome, status) VALUES (?, 0)", nome);
        Long id = jdbc.queryForObject("SELECT id FROM organizacao WHERE nome = ?", Long.class, nome);
        jdbc.update("""
                INSERT INTO unidade_medida
                    (id_organizacao, codigo, descricao, status, criado_em)
                VALUES (?, 'UN', 'Unidade', 0, CURRENT_TIMESTAMP)
                """, id);
        return id;
    }

    private Long unidadeDaOrganizacao(Long id) {
        return jdbc.queryForObject("""
                SELECT id FROM unidade_medida
                WHERE id_organizacao = ? AND codigo = 'UN' AND status = 0
                """, Long.class, id);
    }

    @Test
    void geracaoConcorrenteInicialUsaSequenciaPorOrganizacao() throws Exception {
        Long idUnidadeMedida = unidadeDaOrganizacao(idOrganizacao);
        int quantidade = 8;
        var executor = Executors.newFixedThreadPool(quantidade);
        var inicio = new CountDownLatch(1);
        var resultados = new ArrayList<java.util.concurrent.Future<Long>>();
        try {
            for (int i = 0; i < quantidade; i++) {
                resultados.add(executor.submit(() -> {
                    ORGANIZACAO.set(idOrganizacao);
                    try {
                        if (!inicio.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Inicio nao liberado");
                        return service.cadastrar(new ProdutoRecord("Motor", null, idUnidadeMedida)).getCodigo();
                    } finally {
                        ORGANIZACAO.remove();
                    }
                }));
            }
            inicio.countDown();
            var codigos = new ArrayList<Long>();
            for (var resultado : resultados) codigos.add(resultado.get(30, TimeUnit.SECONDS));
            assertThat(codigos).containsExactlyInAnyOrder(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L);
            assertThat(jdbc.queryForObject("SELECT ultimo_codigo FROM produto_sequencia WHERE id_organizacao = ?",
                    Long.class, idOrganizacao)).isEqualTo(8L);
            Long outraOrganizacao = novaOrganizacao();
            ORGANIZACAO.set(outraOrganizacao);
            assertThat(service.cadastrar(new ProdutoRecord(
                    "Outra org", null, unidadeDaOrganizacao(outraOrganizacao))).getCodigo()).isEqualTo(1L);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rollbackReverteProdutoEContadorENaoReutilizaProdutoRemovido() {
        Long idUnidadeMedida = unidadeDaOrganizacao(idOrganizacao);
        assertThatThrownBy(() -> transacao.executeWithoutResult(status -> {
            service.cadastrar(new ProdutoRecord("Nao confirmado", null, idUnidadeMedida));
            throw new IllegalStateException("Forcar rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM produto WHERE id_organizacao = ?", Long.class,
                idOrganizacao)).isZero();
        var primeiro = service.cadastrar(new ProdutoRecord("Confirmado", null, idUnidadeMedida));
        assertThat(primeiro.getCodigo()).isEqualTo(1L);
        service.excluir(primeiro.getId());
        assertThat(service.listar(PageRequest.of(0, 10), null)).isEmpty();
        assertThatThrownBy(() -> service.detalhar(primeiro.getId())).isInstanceOf(ValidacaoException.class);
        assertThat(service.cadastrar(new ProdutoRecord("Novo", null, idUnidadeMedida)).getCodigo()).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT removido_por FROM produto WHERE id = ?", Long.class,
                primeiro.getId())).isEqualTo(1L);
    }

    @Test
    void pesquisaScopingEImutabilidadeUsamPersistenciaReal() {
        Long idUnidadeMedida = unidadeDaOrganizacao(idOrganizacao);
        var primeiro = service.cadastrar(new ProdutoRecord("Motor 100%_!", "Texto", idUnidadeMedida));
        service.cadastrar(new ProdutoRecord("Motorizado", null, idUnidadeMedida));
        assertThat(service.listar(PageRequest.of(0, 10), "1").getContent()).hasSize(1);
        assertThat(service.listar(PageRequest.of(0, 10), "MOTOR").getContent()).hasSize(2);
        assertThat(service.listar(PageRequest.of(0, 10), "%_!").getContent()).hasSize(1);
        service.atualizar(new AtualizaProdutoRecord(primeiro.getId(), "Motor novo", null, idUnidadeMedida));
        assertThat(service.detalhar(primeiro.getId()).codigo()).isEqualTo("1");
        ORGANIZACAO.set(novaOrganizacao());
        assertThat(service.listar(PageRequest.of(0, 10), null)).isEmpty();
        assertThatThrownBy(() -> service.detalhar(primeiro.getId())).isInstanceOf(ValidacaoException.class);
        assertThatThrownBy(() -> service.excluir(primeiro.getId())).isInstanceOf(ValidacaoException.class);
    }
}
