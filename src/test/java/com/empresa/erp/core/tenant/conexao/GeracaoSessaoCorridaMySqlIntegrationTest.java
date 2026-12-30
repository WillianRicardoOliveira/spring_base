package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;

import jakarta.servlet.Filter;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = {"app.tenant.isolado.execucao-autorizada=true", "app.tenant.revogacao.habilitada=true",
                "app.tenant.reativacao.habilitada=true", "app.tenant.revogacao.cron=-", "app.security.login.reservation-ttl-ms=5000",
                "app.tenant.provisionamento.acionamento.habilitado=false",
                "app.tenant.provisionamento.fluxo-convite.retencao-cron=-"})
@EnabledIfEnvironmentVariable(named = "DPT_IT_GERACAO_CORRIDA_ISOLADA", matches = "true")
@Timeout(90)
@org.junit.jupiter.api.Tag("integracao-externa")
class GeracaoSessaoCorridaMySqlIntegrationTest {

    @Autowired
    private Environment ambiente;
    @Autowired
    private WebApplicationContext contexto;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter filtro;
    @Autowired
    private CheckpointRevogacaoSessoesTenant checkpoint;
    @Autowired
    private ConfiguracaoRevogacaoSuspensaoIsolada.AcionadorRevogacao acionador;
    @MockitoSpyBean
    private UsuarioSessaoService sessoes;

    @Test
    void loginERenovacaoCapturadosAntesDaSuspensaoNaoUsamGeracaoReativada() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = Long.parseLong(entrada("TENANT"));
        assertTrue(tenant > 0 && checkpoint.pendentes(0).isEmpty());
        String hostTenant = host("HOST_TENANT");
        String hostPlataforma = host("HOST_PLATAFORMA");
        var mvc = MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build();
        var json = JsonMapper.builder().build();
        String login = json.writeValueAsString(Map.of("email", entrada("EMAIL"), "senha", entrada("SENHA")));
        String corpo = mvc.perform(post("/login").secure(true).header("Host", hostTenant)
                .contentType(MediaType.APPLICATION_JSON).content(login))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String refresh = json.readTree(corpo).path("refreshToken").asText();
        assertTrue(!refresh.isBlank(), "A sessão inicial não foi emitida.");
        String renovacao = json.writeValueAsString(Map.of("refreshToken", refresh));

        var capturadas = new CountDownLatch(2);
        var liberar = new CountDownLatch(1);
        var cotas = new AtomicInteger(2);
        UsuarioSessaoService alvo = AopTestUtils.getUltimateTargetObject(sessoes);
        doAnswer(chamada -> {
            var geracao = chamada.callRealMethod();
            if (geracao != null && cotas.getAndDecrement() > 0) {
                capturadas.countDown();
                assertTrue(liberar.await(60, TimeUnit.SECONDS), "Operações antigas não foram liberadas.");
            }
            return geracao;
        }).when(alvo).capturarGeracaoDeAutenticacao();

        var executor = Executors.newFixedThreadPool(2);
        try {
            var loginAntigo = executor.submit(() -> mvc.perform(post("/login").secure(true).header("Host", hostTenant)
                    .contentType(MediaType.APPLICATION_JSON).content(login)).andReturn().getResponse());
            var refreshAntigo = executor.submit(() -> mvc.perform(post("/login/refresh").secure(true).header("Host", hostTenant)
                    .contentType(MediaType.APPLICATION_JSON).content(renovacao)).andReturn().getResponse());
            assertTrue(capturadas.await(10, TimeUnit.SECONDS), "Gerações antigas não foram capturadas.");
            mvc.perform(post("/plataforma/tenant/{id}/suspensao", tenant).secure(true).header("Host", hostPlataforma)
                    .header("Authorization", "Bearer " + entrada("TOKEN_SUSPENSAO"))).andExpect(status().isOk());
            var pendentes = checkpoint.pendentes(0);
            assertEquals(1, pendentes.size());
            var pendencia = pendentes.get(0);
            assertEquals(tenant, pendencia.destino().tenantId().longValue());
            acionador.processar();
            assertTrue(checkpoint.pendentes(0).isEmpty(), "O lote da fixture precisa concluir a revogação.");
            mvc.perform(post("/plataforma/tenant/{id}/suspensoes/{revisao}/reativacao", tenant, pendencia.revisao())
                    .secure(true).header("Host", hostPlataforma).header("Authorization", "Bearer " + entrada("TOKEN_REATIVACAO")))
                    .andExpect(status().isOk());

            liberar.countDown();
            for (var futura : java.util.List.of(loginAntigo, refreshAntigo)) {
                var resposta = futura.get(10, TimeUnit.SECONDS);
                assertTrue(resposta.getStatus() >= 400 && resposta.getStatus() < 500);
                var rejeitada = json.readTree(resposta.getContentAsString());
                assertTrue(!rejeitada.hasNonNull("token") && !rejeitada.hasNonNull("refreshToken"),
                        "Operação antiga não pode emitir tokens.");
            }
            mvc.perform(post("/login").secure(true).header("Host", hostTenant).contentType(MediaType.APPLICATION_JSON)
                    .content(login)).andExpect(status().isOk());
        } finally {
            liberar.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @MockitoSpyBean
    private com.empresa.erp.domain.acesso.usuarioLoginTentativa.service.UsuarioLoginTentativaService tentativas;
    @MockitoSpyBean
    private org.springframework.security.authentication.AuthenticationManager autenticador;

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_GERACAO_LOGIN_RESERVA", matches = "true")
    void rejeitaSenhaValidaQuandoMySqlConfirmaExpiracaoDaReserva() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        var antes = estadoLogin();
        assertEquals(0, antes.reservas());
        var observouExpiracao = new java.util.concurrent.atomic.AtomicBoolean();
        doAnswer(chamada -> {
            long prazo = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
            while (System.nanoTime() < prazo) {
                var estado = estadoLogin();
                if (estado.reservas() == 1 && estado.expiradas() == 1) {
                    observouExpiracao.set(true);
                    return chamada.callRealMethod();
                }
                Thread.sleep(50);
            }
            throw new AssertionError("A reserva persistida nao expirou no prazo do ensaio.");
        }).when(tentativas).confirmarSucesso(org.mockito.ArgumentMatchers.any());
        var resposta = loginHttp();
        assertEquals(401, resposta.getStatus());
        assertTrue(observouExpiracao.get());
        conferirSemTokens(resposta);
        var depois = estadoLogin();
        assertEquals(antes.sessoes(), depois.sessoes());
        assertEquals(antes.falhas(), depois.falhas());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_GERACAO_LOGIN_RESERVA", matches = "true")
    void indisponibilidadeDoAutenticadorAbandonaReservaSemPenalizarConta() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        var antes = estadoLogin();
        assertEquals(0, antes.reservas());
        var primeira = new java.util.concurrent.atomic.AtomicBoolean(true);
        doAnswer(chamada -> {
            if (primeira.getAndSet(false)) {
                assertEquals(1, estadoLogin().reservas());
                throw new org.springframework.security.authentication.InternalAuthenticationServiceException(
                        "Indisponibilidade injetada no ensaio isolado.");
            }
            return chamada.callRealMethod();
        }).when(autenticador).authenticate(org.mockito.ArgumentMatchers.any());
        var resposta = loginHttp();
        assertEquals(503, resposta.getStatus());
        conferirSemTokens(resposta);
        assertEquals(antes, estadoLogin());
        assertEquals(200, loginHttp().getStatus());
    }

    private org.springframework.mock.web.MockHttpServletResponse loginHttp() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build();
        String login = JsonMapper.builder().build().writeValueAsString(
                Map.of("email", entrada("EMAIL"), "senha", entrada("SENHA")));
        return mvc.perform(post("/login").secure(true).header("Host", host("HOST_TENANT"))
                .contentType(MediaType.APPLICATION_JSON).content(login)).andReturn().getResponse();
    }

    private static void conferirSemTokens(org.springframework.mock.web.MockHttpServletResponse resposta) throws Exception {
        var corpo = JsonMapper.builder().build().readTree(resposta.getContentAsString());
        assertTrue(!corpo.hasNonNull("token") && !corpo.hasNonNull("refreshToken"));
    }

    private static EstadoLogin estadoLogin() throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_GERACAO_LOGIN_LEITURA",
                "erpdpttenantfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT (SELECT COUNT(*) FROM usuario_sessao s WHERE s.id_usuario = u.id),
                               COALESCE(t.quantidade_falhas, 0), COUNT(r.id),
                               COUNT(CASE WHEN r.expira_em <= UTC_TIMESTAMP(6) THEN 1 END)
                        FROM usuario u LEFT JOIN usuario_login_tentativa t ON t.email = u.email
                        LEFT JOIN usuario_login_tentativa_reserva r ON r.id_tentativa = t.id
                        WHERE u.email = ? GROUP BY u.id, t.quantidade_falhas
                        """)) {
            consulta.setQueryTimeout(3);
            consulta.setString(1, entrada("EMAIL"));
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next(), "Conta descartavel ausente na fixture.");
                var estado = new EstadoLogin(linha.getLong(1), linha.getLong(2), linha.getLong(3), linha.getLong(4));
                assertTrue(!linha.next());
                return estado;
            }
        }
    }

    private record EstadoLogin(long sessoes, long falhas, long reservas, long expiradas) {}

    private static String host(String nome) {
        String valor = entrada(nome);
        assertTrue(valor.matches("[a-z0-9.-]+"));
        return valor;
    }

    private static String entrada(String nome) {
        return OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_GERACAO_" + nome);
    }
}
