package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.core.tenant.conexao.OnboardingMySqlIsoladoFixture;

import jakarta.servlet.Filter;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = {"app.tenant.isolado.execucao-autorizada=true", "app.tenant.revogacao.habilitada=true",
                "app.tenant.reativacao.habilitada=true", "app.tenant.revogacao.cron=-",
                "app.tenant.provisionamento.acionamento.habilitado=false",
                "app.tenant.provisionamento.fluxo-convite.retencao-cron=-"})
@EnabledIfEnvironmentVariable(named = "DPT_IT_REATIVACAO_INTERRUPCAO_ISOLADA", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class ReativacaoCheckpointMySqlIntegrationTest {

    @Autowired
    private Environment ambiente;
    @Autowired
    private WebApplicationContext contexto;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter filtro;
    @MockitoSpyBean
    private ReativacaoTenantCatalogo catalogo;
    @MockitoSpyBean
    private AuditoriaReativacaoTenant auditoria;

    @Test
    void repeteHabilitacaoCentralAposAberturaEmpresarialJaConfirmada() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = id("TENANT");
        long revisao = id("REVISAO");
        long geracao = id("GERACAO");
        String host = entrada("HOST");
        assertTrue(host.matches("[a-z0-9.-]+"));
        String token = "Bearer " + entrada("TOKEN");
        var mvc = MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build();
        var alvo = AopTestUtils.<ReativacaoTenantCatalogo>getUltimateTargetObject(catalogo);
        doReturn(false).doCallRealMethod().when(alvo).concluir(argThat(
                intencao -> intencao.tenant() == tenant && intencao.revisao() == revisao));
        String rota = "/plataforma/tenant/{tenant}/suspensoes/{revisao}/reativacao";

        assertEquals("SUSPENSO", estado(tenant));
        conferirGeracao(tenant, revisao, geracao, true);
        mvc.perform(post(rota, tenant, revisao).secure(true).header("Host", host).header("Authorization", token))
                .andExpect(status().isAccepted());
        conferirGeracao(tenant, revisao, geracao, false);
        assertEquals("SUSPENSO", estado(tenant));

        mvc.perform(post(rota, tenant, revisao).secure(true).header("Host", host).header("Authorization", token))
                .andExpect(status().isOk());
        assertEquals("ATIVO", estado(tenant));
        conferirGeracao(tenant, revisao, geracao, false);
        mvc.perform(post(rota, tenant, revisao).secure(true).header("Host", host).header("Authorization", token))
                .andExpect(status().isOk());
        mvc.perform(post(rota, tenant, revisao + 1).secure(true).header("Host", host).header("Authorization", token))
                .andExpect(status().isConflict());
        verify(alvo, times(2)).concluir(argThat(intencao -> intencao.tenant() == tenant
                && intencao.revisao() == revisao && intencao.geracao() == geracao));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_REATIVACAO_ROLLBACK_AUDITORIA", matches = "true")
    void falhaDaAuditoriaMantemCatalogoBloqueadoAposAberturaEmpresarial() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = id("ROLLBACK_TENANT");
        long revisao = id("ROLLBACK_REVISAO");
        long geracao = id("ROLLBACK_GERACAO");
        String host = entrada("HOST");
        assertTrue(host.matches("[a-z0-9.-]+"));
        String token = "Bearer " + entrada("TOKEN");
        var alvo = AopTestUtils.<AuditoriaReativacaoTenant>getUltimateTargetObject(auditoria);
        org.mockito.Mockito.doThrow(new IllegalStateException("Falha sintetica na auditoria"))
                .when(alvo).confirmar(org.mockito.ArgumentMatchers.eq(tenant),
                        org.mockito.ArgumentMatchers.eq(revisao), org.mockito.ArgumentMatchers.anyLong());

        assertEquals("SUSPENSO", estado(tenant));
        conferirGeracao(tenant, revisao, geracao, true);
        MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build()
                .perform(post("/plataforma/tenant/{tenant}/suspensoes/{revisao}/reativacao", tenant, revisao)
                        .secure(true).header("Host", host).header("Authorization", token))
                .andExpect(status().isInternalServerError());
        verify(alvo).confirmar(org.mockito.ArgumentMatchers.eq(tenant),
                org.mockito.ArgumentMatchers.eq(revisao), org.mockito.ArgumentMatchers.anyLong());
        assertEquals("SUSPENSO", estado(tenant));
        conferirGeracao(tenant, revisao, geracao, false);
    }

    private static String estado(long tenant) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("SELECT estado_ciclo_vida, acesso_habilitado FROM tenant WHERE id = ?")) {
            consulta.setLong(1, tenant);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                String estado = linhas.getString(1);
                assertEquals("ATIVO".equals(estado), linhas.getBoolean(2));
                return estado;
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha de leitura do estado central.");
        }
    }

    private static void conferirGeracao(long tenant, long revisao, long geracao, boolean bloqueada) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_REATIVACAO_AUDITORIA",
                "erpdptonboard[a-z0-9_]{1,48}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT geracao, revisao_suspensao, emissao_bloqueada
                        FROM tenant_seguranca_sessao WHERE id = 1 AND tenant_id = ?
                        """)) {
            consulta.setLong(1, tenant);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(geracao, linhas.getLong(1));
                assertEquals(revisao, linhas.getLong(2));
                assertEquals(bloqueada, linhas.getBoolean(3));
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha de leitura da geração empresarial.");
        }
    }

    private static String entrada(String nome) {
        return OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_REATIVACAO_" + nome);
    }

    private static long id(String nome) {
        String valor = entrada(nome);
        assertTrue(valor.matches("[1-9][0-9]{0,17}"));
        return Long.parseLong(valor);
    }
}
