package com.empresa.erp.domain.cadastro.produto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.record.ProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.AtualizaProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoRepository;
import com.empresa.erp.domain.cadastro.produto.service.ProdutoService;
import com.empresa.erp.domain.cadastro.produto.service.ProdutoSequenciaService;
import com.empresa.erp.domain.cadastro.unidademedida.repository.UnidadeMedidaRepository;
import com.empresa.erp.domain.cadastro.unidademedida.service.UnidadeMedidaService;
import com.empresa.erp.domain.estoque.repository.MovimentoEstoqueRepository;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

import jakarta.persistence.EntityManagerFactory;

/**
 * Integração de produtos com MySQL isolado.
 * Exige uma fonte de dados independente da aplicação e previamente autorizada.
 */
@Execution(ExecutionMode.SAME_THREAD)
@org.junit.jupiter.api.Tag("integracao-externa")
class ProdutoMySqlIntegrationTest {
    private static final ThreadLocal<Long> ORGANIZACAO = new ThreadLocal<>();
    private static AnnotationConfigApplicationContext contexto;
    private static ProdutoService service;
    private static JdbcTemplate jdbc;
    private static TransactionTemplate transacao;
    private static ExecutorService executorPendente;
    private Long idOrganizacao;

    @EnableTransactionManagement
    @EnableJpaAuditing
    @EnableJpaRepositories(basePackageClasses = {
            ProdutoRepository.class,
            OrganizacaoRepository.class,
            UnidadeMedidaRepository.class,
            MovimentoEstoqueRepository.class
    })
    @Import({
            ProdutoService.class,
            ProdutoSequenciaService.class,
            UnidadeMedidaService.class
    })
    static class Config {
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

    private static DataSource fonteMySqlIsolada() {
        return abort("Integração de produtos sem fonte MySQL isolada autorizada.");
    }

    @BeforeAll
    static void iniciarContextoIsolado() {
        DataSource fonte = fonteMySqlIsolada();
        contexto = new AnnotationConfigApplicationContext();
        contexto.registerBean("dataSource", DataSource.class, () -> fonte);
        contexto.register(Config.class);
        contexto.refresh();
        service = contexto.getBean(ProdutoService.class);
        jdbc = new JdbcTemplate(contexto.getBean(DataSource.class));
        transacao = new TransactionTemplate(contexto.getBean(PlatformTransactionManager.class));
    }

    @AfterAll
    static void fecharContexto() {
        try {
            verificarEncerramento();
            if (contexto != null) contexto.close();
        } finally {
            ORGANIZACAO.remove();
        }
    }

    @BeforeEach
    void criarOrganizacao() {
        verificarEncerramento();
        idOrganizacao = novaOrganizacao();
        ORGANIZACAO.set(idOrganizacao);
    }

    private static void verificarEncerramento() {
        if (executorPendente != null && !executorPendente.isTerminated()) {
            throw new IllegalStateException(
                    "Encerramento das tarefas de produtos não confirmado.");
        }
        executorPendente = null;
    }


    /**
     * Prepara organização e catálogo somente na fixture do banco descartável.
     * Não representa implementação do provisionamento da aplicação.
     */
    private Long novaOrganizacao() {
        return transacao.execute(status -> {
            String nome = "Produto teste " + UUID.randomUUID();
            jdbc.update("INSERT INTO organizacao (nome, status) VALUES (?, 0)", nome);
            Long id = jdbc.queryForObject("SELECT id FROM organizacao WHERE nome = ?", Long.class, nome);
            jdbc.update("""
                    INSERT INTO unidade_medida
                        (id_organizacao, codigo, descricao, status, criado_em)
                    VALUES (?, 'UN', 'Unidade', 0, CURRENT_TIMESTAMP)
                    """, id);
            return id;
        });
    }

    private Long unidadeDaOrganizacao(Long id) {
        return jdbc.queryForObject("""
                SELECT id FROM unidade_medida
                WHERE id_organizacao = ? AND codigo = 'UN' AND status = 0
                """, Long.class, id);
    }

    @Test
    void geracaoConcorrenteInicialUsaSequenciaPorOrganizacao() throws Throwable {
        Long idUnidadeMedida = unidadeDaOrganizacao(idOrganizacao);
        int quantidade = 8;
        var inicio = new CountDownLatch(1);
        var resultados = new ArrayList<Future<Long>>(quantidade);
        var codigos = new ArrayList<Long>(quantidade);
        var falhas = new ArrayList<Throwable>(quantidade * 2 + 3);
        var falhasTrabalhadores = Collections.synchronizedList(
                new ArrayList<Throwable>(quantidade));
        boolean interrompida = false;
        var executor = Executors.newFixedThreadPool(quantidade);
        executorPendente = executor;
        try {
            var concluidas = new ExecutorCompletionService<Long>(executor);
            for (int i = 0; i < quantidade; i++) {
                resultados.add(concluidas.submit(() -> {
                    try {
                        ORGANIZACAO.set(idOrganizacao);
                        if (!inicio.await(10, TimeUnit.SECONDS))
                            throw new IllegalStateException("Inicio nao liberado");
                        return service.cadastrar(
                                new ProdutoRecord("Motor", null, idUnidadeMedida)).getCodigo();
                    } catch (Exception | Error falha) {
                        falhasTrabalhadores.add(falha);
                        throw falha;
                    } finally {
                        ORGANIZACAO.remove();
                    }
                }));
            }
            long inicioEspera = System.nanoTime();
            long limiteEspera = TimeUnit.SECONDS.toNanos(30);
            inicio.countDown();
            for (int i = 0; i < quantidade; i++) {
                long restante = limiteEspera - (System.nanoTime() - inicioEspera);
                Future<Long> resultado = restante > 0
                        ? concluidas.poll(restante, TimeUnit.NANOSECONDS)
                        : concluidas.poll();
                if (resultado == null) {
                    throw new TimeoutException(
                            "Tempo excedido na geração concorrente de produtos.");
                }
                codigos.add(resultado.get());
            }
        } catch (ExecutionException falha) {
            falhas.add(falha.getCause() != null ? falha.getCause() : falha);
        } catch (InterruptedException falha) {
            interrompida = true;
            falhas.add(falha);
        } catch (Exception | Error falha) {
            falhas.add(falha);
        } finally {
            try {
                encerrarTarefas(executor, resultados, falhas);
            } finally {
                if (interrompida) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        synchronized (falhasTrabalhadores) {
            for (int i = 0; i < falhasTrabalhadores.size(); i++) {
                falhas.add(falhasTrabalhadores.get(i));
            }
        }
        propagarFalhas(falhas);

        assertThat(codigos).containsExactlyInAnyOrder(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L);
        assertThat(jdbc.queryForObject("SELECT ultimo_codigo FROM produto_sequencia WHERE id_organizacao = ?",
                Long.class, idOrganizacao)).isEqualTo(8L);
        Long outraOrganizacao = novaOrganizacao();
        ORGANIZACAO.set(outraOrganizacao);
        assertThat(service.cadastrar(new ProdutoRecord(
                "Outra org", null, unidadeDaOrganizacao(outraOrganizacao))).getCodigo()).isEqualTo(1L);
    }

    private static void encerrarTarefas(
            ExecutorService executor, List<Future<Long>> resultados,
            List<Throwable> falhas) {
        for (Future<Long> resultado : resultados) {
            try {
                resultado.cancel(true);
            } catch (RuntimeException | Error falha) {
                falhas.add(falha);
            }
        }

        try {
            executor.shutdownNow();
        } catch (RuntimeException | Error falha) {
            falhas.add(falha);
        }

        try {
            if (executor.awaitTermination(30, TimeUnit.SECONDS)) {
                executorPendente = null;
            } else {
                falhas.add(new IllegalStateException(
                        "Encerramento das tarefas de produtos não confirmado."));
            }
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            falhas.add(falha);
        } catch (RuntimeException | Error falha) {
            falhas.add(falha);
        }
    }

    private static void propagarFalhas(List<Throwable> falhas) throws Throwable {
        if (falhas.isEmpty()) {
            return;
        }

        for (Throwable falha : falhas) {
            if (falha instanceof VirtualMachineError || falha instanceof ThreadDeath) {
                throw falha;
            }
        }

        Throwable principal = falhas.get(0);
        if (falhas.size() == 1) {
            throw principal;
        }

        Set<Throwable> registradas =
                Collections.newSetFromMap(new IdentityHashMap<>());
        registradas.add(principal);

        AssertionError conjunto = null;
        for (Throwable falha : falhas) {
            if (registradas.add(falha)) {
                if (conjunto == null) {
                    conjunto = new AssertionError(
                            "Falhas simultâneas na integração de produtos.",
                            principal);
                }
                conjunto.addSuppressed(falha);
            }
        }

        if (conjunto != null) {
            throw conjunto;
        }
        throw principal;
    }

    @Test
    void rollbackReverteProdutoEContadorENaoReutilizaProdutoRemovido() {
        Long idUnidadeMedida = unidadeDaOrganizacao(idOrganizacao);
        var rollbackIntencional = new IllegalStateException("Forcar rollback");
        assertThatThrownBy(() -> transacao.executeWithoutResult(status -> {
            var produto = service.cadastrar(
                    new ProdutoRecord("Nao confirmado", null, idUnidadeMedida));
            assertThat(produto.getCodigo()).isEqualTo(1L);
            assertThat(produto.getId()).isNotNull();
            contexto.getBean(ProdutoRepository.class).flush();
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM produto
                    WHERE id = ? AND id_organizacao = ? AND codigo = ?
                    """, Long.class, produto.getId(), idOrganizacao, 1L))
                    .isEqualTo(1L);
            assertThat(jdbc.queryForObject("""
                    SELECT ultimo_codigo FROM produto_sequencia
                    WHERE id_organizacao = ?
                    """, Long.class, idOrganizacao))
                    .isEqualTo(1L);
            throw rollbackIntencional;
        })).isSameAs(rollbackIntencional);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM produto WHERE id_organizacao = ?", Long.class,
                idOrganizacao)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM produto_sequencia WHERE id_organizacao = ?",
                Long.class, idOrganizacao)).isZero();
        var primeiro = service.cadastrar(new ProdutoRecord("Confirmado", null, idUnidadeMedida));
        assertThat(primeiro.getCodigo()).isEqualTo(1L);
        service.excluir(primeiro.getId());
        assertThat(service.listar(PageRequest.of(0, 10), null)).isEmpty();
        assertThatThrownBy(() -> service.detalhar(primeiro.getId())).isInstanceOf(ValidacaoException.class);
        assertThat(service.cadastrar(new ProdutoRecord("Novo", null, idUnidadeMedida)).getCodigo()).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT removido_por FROM produto WHERE id = ?", Long.class,
                primeiro.getId())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM produto
                WHERE id = ? AND id_organizacao = ?
                  AND codigo = ? AND status = ?
                """, Long.class, primeiro.getId(), idOrganizacao,
                1L, StatusEnum.REMOVIDO.ordinal())).isEqualTo(1L);
    }

    @Test
    void pesquisaScopingEImutabilidadeUsamPersistenciaReal() {
        Long idUnidadeMedida = unidadeDaOrganizacao(idOrganizacao);
        var primeiro = service.cadastrar(
                new ProdutoRecord("Motor %_!", "Texto", idUnidadeMedida));
        var segundo = service.cadastrar(
                new ProdutoRecord("Motorizado", null, idUnidadeMedida));
        var terceiro = service.cadastrar(
                new ProdutoRecord("Filtro %", null, idUnidadeMedida));
        assertThat(service.listar(PageRequest.of(0, 10), "1").getContent())
                .extracting(produto -> produto.id())
                .containsExactly(primeiro.getId());
        assertThat(service.listar(PageRequest.of(0, 10), "MOTOR").getContent())
                .extracting(produto -> produto.id())
                .containsExactlyInAnyOrder(primeiro.getId(), segundo.getId());
        assertThat(service.listar(PageRequest.of(0, 10), "%").getContent())
                .extracting(produto -> produto.id())
                .containsExactlyInAnyOrder(primeiro.getId(), terceiro.getId());
        assertThat(service.listar(PageRequest.of(0, 10), "_").getContent())
                .extracting(produto -> produto.id())
                .containsExactly(primeiro.getId());
        assertThat(service.listar(PageRequest.of(0, 10), "%_!").getContent())
                .extracting(produto -> produto.id())
                .containsExactly(primeiro.getId());
        service.atualizar(new AtualizaProdutoRecord(primeiro.getId(), "Motor novo", null, idUnidadeMedida));
        assertThat(service.detalhar(primeiro.getId()).codigo()).isEqualTo("1");
        ORGANIZACAO.set(novaOrganizacao());
        assertThat(service.listar(PageRequest.of(0, 10), null)).isEmpty();
        assertThatThrownBy(() -> service.detalhar(primeiro.getId())).isInstanceOf(ValidacaoException.class);
        assertThatThrownBy(() -> service.excluir(primeiro.getId())).isInstanceOf(ValidacaoException.class);
    }
}
