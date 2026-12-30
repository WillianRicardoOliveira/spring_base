package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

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
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.domain.plataforma.tenant.repository.AtivacaoTenantPlataformaRepository;

import jakarta.servlet.Filter;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = {"app.tenant.provisionamento.acionamento.habilitado=false",
                "app.tenant.provisionamento.fluxo-convite.retencao-cron=-"})
@EnabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_ATIVACAO_COMMIT", matches = "true")
@Timeout(40)
@org.junit.jupiter.api.Tag("integracao-externa")
class AtivacaoTenantCommitMySqlIntegrationTest {
    @Autowired private Environment ambiente;
    @Autowired private WebApplicationContext contexto;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter filtro;
    @MockitoSpyBean private AtivacaoTenantPlataformaRepository catalogo;

    @Test
    void ingressoPermaneceBloqueadoAteCommitDaAtivacao() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = Long.parseLong(entrada("TENANT"));
        long operacao = Long.parseLong(entrada("OPERACAO"));
        assertTrue(tenant > 0 && operacao > 0);
        var depoisDaGravacao = new CountDownLatch(1);
        var liberarCommit = new CountDownLatch(1);
        AtivacaoTenantPlataformaRepository alvo = AopTestUtils.getUltimateTargetObject(catalogo);
        org.mockito.Mockito.doAnswer(chamada -> {
            var resultado = chamada.callRealMethod();
            assertEquals("ATIVADA", resultado.toString());
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            depoisDaGravacao.countDown();
            assertTrue(liberarCommit.await(12, TimeUnit.SECONDS));
            return resultado;
        }).when(alvo).confirmar(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyLong());

        var mvc = MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build();
        var json = JsonMapper.builder().build();
        String credenciais = json.writeValueAsString(Map.of("email", entrada("EMAIL"), "senha", entrada("SENHA")));
        var executor = Executors.newFixedThreadPool(2);
        try {
            var ativacao = executor.submit(() -> mvc.perform(post(
                    "/plataforma/tenant/{tenant}/provisionamentos/{operacao}/ativacao", tenant, operacao)
                    .secure(true).header("Host", entrada("HOST_PLATAFORMA"))
                    .header("Authorization", "Bearer " + entrada("TOKEN_ATIVACAO")))
                    .andReturn().getResponse().getStatus());
            assertTrue(depoisDaGravacao.await(10, TimeUnit.SECONDS));
            var anterior = executor.submit(() -> mvc.perform(post("/login").secure(true).header("Host", entrada("HOST_TENANT"))
                    .contentType(MediaType.APPLICATION_JSON).content(credenciais)).andReturn().getResponse())
                    .get(5, TimeUnit.SECONDS);
            assertTrue(anterior.getStatus() >= 400 && anterior.getStatus() < 500);
            var rejeitada = json.readTree(anterior.getContentAsString());
            assertFalse(rejeitada.hasNonNull("token") || rejeitada.hasNonNull("refreshToken"));
            liberarCommit.countDown();
            assertEquals(200, ativacao.get(8, TimeUnit.SECONDS));
            assertEquals(200, mvc.perform(post("/login").secure(true).header("Host", entrada("HOST_TENANT"))
                    .contentType(MediaType.APPLICATION_JSON).content(credenciais)).andReturn().getResponse().getStatus());
        } finally {
            liberarCommit.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static String entrada(String chave) {
        return OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_PILOTO_ATIVACAO_" + chave);
    }
}
