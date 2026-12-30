package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.domain.plataforma.tenant.repository.AtivacaoTenantPlataformaRepository;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.tenant.provisionamento.fluxo-convite.retencao-cron=-")
@ActiveProfiles("dev")

@EnabledIfEnvironmentVariable(named = "DPT_IT_P03_HTTP_CONVITES_MEMORIA", matches = "true")
@EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_P03_63267", matches = "true")
@Timeout(120)
@org.junit.jupiter.api.Tag("integracao-externa")
class OnboardingConvitesMemoriaP03IntegrationTest {

    private static final String CONVITE = "/plataforma/organizacao/convite";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private Environment ambiente;
    @Autowired private WebApplicationContext contexto;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter filtro;
    @TestBean(name = "entregaConviteProvisionamentoSmtp", methodName = "criarCaixa", enforceOverride = true)
    private EntregaConviteProvisionamentoPort transporte;

    static EntregaConviteProvisionamentoPort criarCaixa() {
        if (!"true".equals(System.getenv("DPT_IT_P03_HTTP_CONVITES_MEMORIA"))
                || !"true".equals(System.getenv("DPT_IT_ONBOARDING_P03_63267"))) {
            throw new IllegalStateException("A captura exige o ensaio isolado P03.");
        }
        return new CapturaConviteOnboardingP03.Caixa();
    }

    private CapturaConviteOnboardingP03.Caixa caixa() {
        return (CapturaConviteOnboardingP03.Caixa) transporte;
    }
    @MockitoSpyBean private AtivacaoTenantPlataformaRepository catalogo;

    @Test
    void aceitaUmaVezEIsolaAteOCommitDeCadaTenant() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        var mvc = MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build();
        var a = fixture("A"); var b = fixture("B");
        assertNotEquals(a.tenant(), b.tenant());
        assertNotEquals(a.operacao(), b.operacao());
        assertNotEquals(a.host(), b.host());
        try {
            aceitar(mvc, a);
            aceitar(mvc, b);
            negarLogin(mvc, a, a);
            negarLogin(mvc, b, b);
            ativarComBarreira(mvc, a, b);
            assertEquals(200, login(mvc, a, a).getStatus());
            negarLogin(mvc, b, b);
            negarLogin(mvc, b, a);
            assertEquals(200, ativar(mvc, b));
            assertEquals(200, login(mvc, b, b).getStatus());
            negarLogin(mvc, a, b);
            negarLogin(mvc, b, a);
        } finally {
            caixa().limpar();
        }
    }

    private void aceitar(MockMvc mvc, Fixture f) throws Exception {
        String token = aguardarConvite(f);
        var dados = Map.of("operacao", f.operacao(), "subdominio", f.subdominio(), "token", token);
        var aceite = new java.util.HashMap<String, Object>(dados);
        aceite.put("senha", f.senha());
        String consulta = CONVITE + "/consulta?fluxo=onboarding";
        String aceiteHttp = CONVITE + "/aceite/novo-usuario?fluxo=onboarding";
        assertEquals(204, postJson(mvc, entrada("HOST_PLATAFORMA"), consulta, dados).getStatus());
        assertEquals(204, postJson(mvc, entrada("HOST_PLATAFORMA"), aceiteHttp, aceite).getStatus());
        assertEquals(404, postJson(mvc, entrada("HOST_PLATAFORMA"), consulta, dados).getStatus());
        // A repetição com a mesma credencial confirma idempotência, sem novo consumo.
        assertEquals(204, postJson(mvc, entrada("HOST_PLATAFORMA"), aceiteHttp, aceite).getStatus());
        assertEquals(404, postJson(mvc, entrada("HOST_PLATAFORMA"), consulta, dados).getStatus());
    }

    private String aguardarConvite(Fixture f) throws Exception {
        long limite = System.nanoTime() + Duration.ofSeconds(25).toNanos();
        try (var c = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = c.prepareStatement("""
                        SELECT chave_evento FROM tenant_provisionamento_evento
                        WHERE operacao_id = ? AND tipo_evento = 'EFEITO_SOLICITADO'
                          AND etapa_posterior = 'ENVIAR_CONVITE'
                        """)) {
            consulta.setQueryTimeout(3);
            consulta.setLong(1, f.operacao());
            while (System.nanoTime() - limite < 0) {
                try (var linhas = consulta.executeQuery()) {
                    if (linhas.next()) {
                        byte[] bytes = linhas.getBytes(1);
                        assertTrue(bytes != null && bytes.length == 16 && !linhas.next());
                        var buffer = ByteBuffer.wrap(bytes);
                        var chave = new UUID(buffer.getLong(), buffer.getLong());
                        var token = caixa().token(f.operacao(), chave, f.subdominio(), f.email());
                        if (token.isPresent()) {
                            return token.get();
                        }
                    }
                }
                Thread.sleep(200);
            }
        }
        throw new AssertionError("Convite correlacionado indisponível no contexto do ensaio.");
    }

    private void ativarComBarreira(MockMvc mvc, Fixture a, Fixture b) throws Exception {
        var escrita = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        AtivacaoTenantPlataformaRepository alvo = AopTestUtils.getUltimateTargetObject(catalogo);
        org.mockito.Mockito.doAnswer(invocacao -> {
            var resultado = invocacao.callRealMethod();
            AtivacaoTenantPlataformaRepository.Candidata candidata = invocacao.getArgument(0);
            if (candidata.tenant() == a.tenant()) {
                assertEquals(AtivacaoTenantPlataformaRepository.Resultado.ATIVADA, resultado);
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                escrita.countDown();
                assertTrue(commit.await(12, TimeUnit.SECONDS));
            }
            return resultado;
        }).when(alvo).confirmar(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyLong());
        var executor = Executors.newSingleThreadExecutor();
        try {
            var ativacao = executor.submit(() -> ativar(mvc, a));
            assertTrue(escrita.await(10, TimeUnit.SECONDS));
            negarLogin(mvc, a, a);
            negarLogin(mvc, b, b);
            commit.countDown();
            assertEquals(200, ativacao.get(10, TimeUnit.SECONDS));
        } finally {
            commit.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private int ativar(MockMvc mvc, Fixture f) throws Exception {
        return mvc.perform(post("/plataforma/tenant/{tenant}/provisionamentos/{operacao}/ativacao",
                f.tenant(), f.operacao()).secure(true).header("Host", entrada("HOST_PLATAFORMA"))
                .header("Authorization", "Bearer " + entrada("TOKEN_ATIVACAO")))
                .andReturn().getResponse().getStatus();
    }

    private static org.springframework.mock.web.MockHttpServletResponse login(MockMvc mvc, Fixture destino,
            Fixture credencial) throws Exception {
        return postJson(mvc, destino.host(), "/login",
                Map.of("email", credencial.email(), "senha", credencial.senha()));
    }

    private static void negarLogin(MockMvc mvc, Fixture destino, Fixture credencial) throws Exception {
        var resposta = login(mvc, destino, credencial);
        assertTrue(resposta.getStatus() >= 400 && resposta.getStatus() < 500);
        var dados = JSON.readTree(resposta.getContentAsString());
        assertFalse(dados.hasNonNull("token") || dados.hasNonNull("refreshToken"));
    }

    private static org.springframework.mock.web.MockHttpServletResponse postJson(MockMvc mvc, String host,
            String caminho, Map<String, ?> dados) throws Exception {
        return mvc.perform(post(caminho.replace("?fluxo=onboarding", ""))
                .secure(true).header("Host", host).contentType(MediaType.APPLICATION_JSON)
                .queryParams(caminho.endsWith("?fluxo=onboarding")
                        ? new org.springframework.util.LinkedMultiValueMap<>(Map.of("fluxo", java.util.List.of("onboarding")))
                        : new org.springframework.util.LinkedMultiValueMap<>())
                .content(JSON.writeValueAsBytes(dados))).andReturn().getResponse();
    }

    private static Fixture fixture(String sufixo) {
        return new Fixture(Long.parseLong(entrada("TENANT_" + sufixo)), Long.parseLong(entrada("OPERACAO_" + sufixo)),
                entrada("SUBDOMINIO_" + sufixo), entrada("HOST_TENANT_" + sufixo),
                "administrador-" + sufixo.toLowerCase(java.util.Locale.ROOT) + "@onboarding.invalid",
                entrada("SENHA_ACEITE_" + sufixo));
    }

    private static String entrada(String chave) {
        return OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_P03_HTTP_" + chave);
    }

    private record Fixture(long tenant, long operacao, String subdominio, String host, String email, String senha) {
        @Override public String toString() { return "Fixture[conteudo=REDACTED]"; }
    }
}

