package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.service.RevogacaoIdentidadeExternaService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;
import com.empresa.erp.domain.usuario.service.TrocaSenhaTenantService;

@SpringBootTest(classes = {ApplicationDptIsolado.class,
        SegurancaContaTenantMySqlIntegrationTest.InterrupcaoComprovante.class},
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@EnabledIfEnvironmentVariable(named = "DPT_IT_SEGURANCA_CONTA", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class SegurancaContaTenantMySqlIntegrationTest {
    private static final String PREFIXO = "DPT_IT_SEGURANCA_CONTA_";

    @Autowired private Environment ambiente;
    @Autowired private AuthenticationManager autenticador;
    @Autowired private ContextoOrigemPersistencia origem;
    @Autowired private ContextoTenant tenant;
    @Autowired private UsuarioSessaoService sessoes;
    @Autowired private org.springframework.beans.factory.ObjectProvider<TrocaSenhaTenantService> troca;
    @Autowired private RevogacaoIdentidadeExternaService identidades;
    @MockitoSpyBean private DiarioRevogacaoTenant diario;

    @BeforeEach
    void conferirFixture() throws Exception {
        assertEquals(1, java.util.List.of("LOGIN_ANTIGO", "LOGIN_TROCA_CONCORRENTE", "LOGIN_SENHA_REUTILIZADA", "CHECKPOINT_SENHA", "IDENTIDADE", "ROLLBACK_SENHA", "ROLLBACK_RESET", "RESET_INVALIDO").stream()
                .filter(modo -> "true".equals(System.getenv(PREFIXO + modo))).count());
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        try (var conexao = central(); var consulta = conexao.prepareStatement("""
                SELECT l.nome_banco FROM tenant t JOIN localizacao_banco_tenant l
                  ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                WHERE t.id = ? AND t.estado_ciclo_vida = 'ATIVO' AND l.estado_localizacao = 'PRONTA'
                """)) {
            consulta.setLong(1, numero("TENANT"));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(entrada("EMPRESA_SCHEMA"), linhas.getString(1));
                assertFalse(linhas.next());
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_SEGURANCA_CONTA_LOGIN_ANTIGO", matches = "true")
    void autenticaAntesDaTrocaERecusaEmissaoPosterior() {
        emRequisicao(() -> {
            var geracao = sessoes.capturarGeracaoDeAutenticacao();
            var anterior = (UsuarioAutenticado) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            assertNotNull(anterior.getUsuario().getRevisaoCredencial());
            trocar();
            assertThrows(BadCredentialsException.class, () -> sessoes.criarSessao(
                    anterior.getUsuario(), UUID.randomUUID().toString(), "127.0.0.1", null, geracao));
        });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_SEGURANCA_CONTA_CHECKPOINT_SENHA", matches = "true")
    void perdeConfirmacaoMasPreservaRevisaoEComprovante() throws Exception {
        var original = new AtomicReference<Evento>();
        var interrupcao = new IllegalStateException("Interrupcao da confirmacao central.");
        org.mockito.Mockito.doAnswer(chamada -> {
            original.set(chamada.getArgument(0));
            throw interrupcao;
        }).when(diario).confirmar(org.mockito.ArgumentMatchers.argThat(e -> e != null
                        && e.tenant() == numero("TENANT") && e.tipo() == Tipo.CREDENCIAL_USUARIO),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
        emRequisicao(() -> assertSame(interrupcao, assertThrows(IllegalStateException.class, this::trocar)));
        var evento = original.get();
        assertNotNull(evento);
        assertEquals(numero("ATOR"), evento.alvo());
        assertEquals("INTENCAO", estadoCentral(evento));
        assertEquals("EXECUTADA", resultadoEmpresarial(evento));
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement("""
                SELECT u.revisao_credencial, (SELECT COUNT(*) FROM usuario_sessao s
                    WHERE s.id_usuario = u.id AND s.status = 0)
                FROM usuario u WHERE u.id = ?
                """)) {
            consulta.setLong(1, evento.alvo());
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(evento.revisao() + 1, linhas.getLong(1));
                assertEquals(0, linhas.getLong(2));
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_SEGURANCA_CONTA_IDENTIDADE", matches = "true")
    void confirmaRevogacaoPelaIdentidadeERepeticaoNaoMudaARevisao() throws Exception {
        long vinculo = numero("VINCULO");
        var evento = new AtomicReference<Evento>();
        org.mockito.Mockito.doAnswer(chamada -> {
            assertTrue(evento.compareAndSet(null, chamada.getArgument(0)));
            return chamada.callRealMethod();
        }).when(diario).confirmar(org.mockito.ArgumentMatchers.argThat(e -> e != null
                        && e.tenant() == numero("TENANT") && e.tipo() == Tipo.IDENTIDADE_EXTERNA),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
        emRequisicao(() -> {
            identidades.revogarProprioVinculo(vinculo);
            identidades.revogarProprioVinculo(vinculo);
        });
        var confirmado = evento.get();
        assertNotNull(confirmado);
        assertEquals(vinculo, confirmado.alvo());
        assertEquals(numero("ATOR"), confirmado.atorEmpresarial());
        assertEquals("CONFIRMADA", estadoCentral(confirmado));
        assertEquals("EXECUTADA", resultadoEmpresarial(confirmado));
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement("""
                SELECT revisao_seguranca FROM usuario_identidade_externa
                WHERE id = ? AND id_usuario = ? AND revogado_em IS NOT NULL
                """)) {
            consulta.setLong(1, vinculo);
            consulta.setLong(2, numero("ATOR"));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(confirmado.revisao() + 1, linhas.getLong(1));
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_SEGURANCA_CONTA_ROLLBACK_SENHA", matches = "true")
    void falhaNaV0013ReverteSenhaRevisaoESessoes() throws Exception {
        var anterior = consultarConta(numero("ATOR"));
        assertTrue(anterior.sessoesAtivas() > 0, "A fixture deve ter sessao ativa para verificar o rollback.");
        var original = new AtomicReference<Evento>();
        org.mockito.Mockito.doAnswer(chamada -> {
            var resultado = chamada.callRealMethod();
            original.set(chamada.getArgument(0));
            return resultado;
        }).when(diario).registrar(org.mockito.ArgumentMatchers.argThat(e -> e != null
                && e.tenant() == numero("TENANT") && e.tipo() == Tipo.CREDENCIAL_USUARIO),
                org.mockito.ArgumentMatchers.any());
        var interrupcao = new IllegalStateException("Interrupcao de teste antes da gravacao na V0013.");
        InterrupcaoComprovante.FALHA.set(interrupcao);
        try {
            emRequisicao(() -> {
                var falha = assertThrows(RuntimeException.class, this::trocar);
                assertTrue(java.util.stream.Stream.<Throwable>iterate(falha, java.util.Objects::nonNull, Throwable::getCause)
                        .anyMatch(causa -> causa == interrupcao));
            });
        } finally {
            InterrupcaoComprovante.FALHA.remove();
        }
        assertEquals(anterior, consultarConta(numero("ATOR")));
        assertNotNull(original.get());
        assertEquals("INTENCAO", estadoCentral(original.get()));
        emRequisicao(() -> assertTrue(SecurityContextHolder.getContext().getAuthentication().isAuthenticated()));
    }

    @Autowired private org.springframework.beans.factory.ObjectProvider<
            com.empresa.erp.domain.usuario.service.RedefinicaoSenhaTokenTenantService> reset;

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_SEGURANCA_CONTA_RESET_INVALIDO", matches = "true")
    void rejeitaTokenIncompativelSemAlterarConta() throws Exception {
        var anterior = consultarConta(numero("ATOR"));
        long consumidos = tokensConsumidos();
        emRequisicao(() -> assertThrows(com.empresa.erp.core.exception.ValidacaoException.class,
                this::redefinirComTokenDaFixture));
        assertEquals(anterior, consultarConta(numero("ATOR")));
        assertEquals(consumidos, tokensConsumidos());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_SEGURANCA_CONTA_ROLLBACK_RESET", matches = "true")
    void falhaNaV0013ReverteTambemOConsumoDoToken() throws Exception {
        var anterior = consultarConta(numero("ATOR"));
        assertTrue(anterior.sessoesAtivas() > 0);
        long consumidos = tokensConsumidos();
        var interrupcao = new IllegalStateException("Interrupcao de teste na V0013.");
        InterrupcaoComprovante.FALHA.set(interrupcao);
        try {
            emRequisicao(() -> {
                var falha = assertThrows(RuntimeException.class, this::redefinirComTokenDaFixture);
                assertTrue(java.util.stream.Stream.<Throwable>iterate(falha, java.util.Objects::nonNull,
                        Throwable::getCause).anyMatch(causa -> causa == interrupcao));
            });
        } finally {
            InterrupcaoComprovante.FALHA.remove();
        }
        assertEquals(anterior, consultarConta(numero("ATOR")));
        assertEquals(consumidos, tokensConsumidos());
    }

    private void redefinirComTokenDaFixture() {
        reset.getObject().redefinir(UUID.randomUUID(), entrada("RESET_TOKEN"), entrada("SENHA_NOVA"));
    }

    private static long tokensConsumidos() throws Exception {
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement("""
                SELECT COUNT(*) FROM usuario_recuperacao_credencial
                WHERE usuario_id = ? AND consumido_em IS NOT NULL
                """)) {
            consulta.setLong(1, numero("ATOR"));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getLong(1);
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_SEGURANCA_CONTA_LOGIN_SENHA_REUTILIZADA", matches = "true")
    void rejeitaEmissaoAntigaMesmoQuandoSenhaOriginalVolta() throws Exception {
        var contaOriginal = consultarConta(numero("ATOR"));
        emRequisicao(() -> {
            var geracao = sessoes.capturarGeracaoDeAutenticacao();
            var anterior = (UsuarioAutenticado) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            trocar();
            troca.getObject().trocar(UUID.randomUUID(), entrada("SENHA_NOVA"), entrada("SENHA_ATUAL"));
            assertThrows(BadCredentialsException.class, () -> sessoes.criarSessao(
                    anterior.getUsuario(), UUID.randomUUID().toString(), "127.0.0.1", null, geracao));
        });
        var contaAtual = consultarConta(numero("ATOR"));
        assertEquals(contaOriginal.revisao() + 2, contaAtual.revisao());
        assertEquals(0, contaAtual.sessoesAtivas());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_SEGURANCA_CONTA_LOGIN_TROCA_CONCORRENTE", matches = "true")
    void trocaConcorrenteAposAutenticacaoImpedeGravacaoDaSessao() throws Exception {
        var autenticado = new java.util.concurrent.CountDownLatch(1);
        var alterado = new java.util.concurrent.CountDownLatch(1);
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var login = executor.submit(() -> emRequisicao(() -> {
                var credencial = (UsuarioAutenticado) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
                var geracao = sessoes.capturarGeracaoDeAutenticacao();
                autenticado.countDown();
                aguardar(alterado);
                assertThrows(BadCredentialsException.class, () -> sessoes.criarSessao(
                        credencial.getUsuario(), UUID.randomUUID().toString(), "127.0.0.1", null, geracao));
            }));
            aguardar(autenticado);
            emRequisicao(this::trocar);
            alterado.countDown();
            login.get(15, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(0, consultarConta(numero("ATOR")).sessoesAtivas());
        } finally {
            alterado.countDown();
            executor.shutdownNow();
        }
    }

    private static void aguardar(java.util.concurrent.CountDownLatch marco) {
        try {
            assertTrue(marco.await(15, java.util.concurrent.TimeUnit.SECONDS), "Prazo da coordenacao do ensaio.");
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Ensaio interrompido.");
        }
    }

    private static Conta consultarConta(long usuario) throws Exception {
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement("""
                SELECT u.revisao_credencial, (SELECT COUNT(*) FROM usuario_sessao s
                    WHERE s.id_usuario = u.id AND s.status = 0)
                FROM usuario u WHERE u.id = ?
                """)) {
            consulta.setLong(1, usuario);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                return new Conta(linhas.getLong(1), linhas.getLong(2));
            }
        }
    }

    private record Conta(long revisao, long sessoesAtivas) {}

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class InterrupcaoComprovante {
        private static final ThreadLocal<RuntimeException> FALHA = new ThreadLocal<>();

        @org.springframework.context.annotation.Bean
        static org.springframework.beans.factory.config.BeanPostProcessor interromperReciboDeConta() {
            return new org.springframework.beans.factory.config.BeanPostProcessor() {
                @Override
                public Object postProcessBeforeInitialization(Object bean, String name) {
                    if ("tenantEntityManagerFactory".equals(name)
                            && bean instanceof org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean fabrica) {
                        var propriedades = new java.util.HashMap<>(fabrica.getJpaPropertyMap());
                        propriedades.put("hibernate.session_factory.statement_inspector",
                                (org.hibernate.resource.jdbc.spi.StatementInspector) sql -> {
                                    var falha = FALHA.get();
                                    if (falha != null && sql.stripLeading().toLowerCase(java.util.Locale.ROOT)
                                            .startsWith("insert into tenant_recibo_alteracao_seguranca")) {
                                        throw falha;
                                    }
                                    return sql;
                                });
                        fabrica.setJpaPropertyMap(propriedades);
                    }
                    return bean;
                }
            };
        }
    }


    private void trocar() {
        troca.getObject().trocar(UUID.randomUUID(), entrada("SENHA_ATUAL"), entrada("SENHA_NOVA"));
    }

    private void emRequisicao(Runnable acao) {
        var requisicao = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(requisicao);
        try {
            tenant.definir(numero("TENANT"));
            origem.definirTenant();
            var autenticacao = autenticador.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(entrada("EMAIL"), entrada("SENHA_ATUAL")));
            assertTrue(autenticacao.isAuthenticated());
            assertEquals(numero("ATOR"), ((UsuarioAutenticado) autenticacao.getPrincipal()).getId());
            SecurityContextHolder.getContext().setAuthentication(autenticacao);
            acao.run();
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
            requisicao.requestCompleted();
        }
    }

    private static String estadoCentral(Evento evento) throws Exception {
        try (var conexao = central(); var consulta = conexao.prepareStatement("""
                SELECT estado FROM tenant_revogacao_seguranca WHERE tenant_id = ? AND evento_id = ?
                """)) {
            consulta.setLong(1, evento.tenant());
            consulta.setBytes(2, bytes(evento));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getString(1);
            }
        }
    }

    private static String resultadoEmpresarial(Evento evento) throws Exception {
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement("""
                SELECT resultado FROM tenant_recibo_alteracao_seguranca
                WHERE tenant_id = ? AND evento_id = ? AND alvo_id = ? AND revisao_produtor = ?
                """)) {
            consulta.setLong(1, evento.tenant());
            consulta.setBytes(2, bytes(evento));
            consulta.setLong(3, evento.alvo());
            consulta.setLong(4, evento.revisao());
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getString(1);
            }
        }
    }

    private static byte[] bytes(Evento evento) {
        return java.nio.ByteBuffer.allocate(16).putLong(evento.id().getMostSignificantBits())
                .putLong(evento.id().getLeastSignificantBits()).array();
    }

    private static java.sql.Connection central() throws Exception {
        return OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA", "erpdptcentralfixture[a-z0-9_]{1,37}", true);
    }

    private static java.sql.Connection empresarial() throws Exception {
        return OnboardingMySqlIsoladoFixture.conectar(PREFIXO + "EMPRESA", "erpdpttenant[a-z0-9_]{1,45}", true);
    }

    private static String entrada(String chave) { return OnboardingMySqlIsoladoFixture.ambiente(PREFIXO + chave); }
    private static long numero(String chave) { return Long.parseLong(entrada(chave)); }
}
