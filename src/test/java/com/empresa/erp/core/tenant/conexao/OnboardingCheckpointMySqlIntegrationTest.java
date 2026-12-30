package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;

import jakarta.servlet.Filter;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.tenant.isolado.execucao-autorizada=false")
@EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_INTERROMPER_CHECKPOINT", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class OnboardingCheckpointMySqlIntegrationTest {

    @Autowired
    private WebApplicationContext contexto;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter filtro;
    @MockitoSpyBean
    private OperacaoProvisionamentoTenantPlataformaRepository operacoes;

    @Test
    void recuperaCheckpointSemConsumirNovamenteOConvite() throws Exception {
        long operacao = id("OPERACAO");
        long tenant = id("TENANT");
        long localizacao = id("LOCALIZACAO");
        long geracao = id("GERACAO");
        String host = ambiente("HOST_PLATAFORMA");
        assertTrue(host.matches("[a-z0-9.-]+"), "Host de plataforma inválido.");
        var json = JsonMapper.builder().build();
        var mvc = MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build();
        OperacaoProvisionamentoTenantPlataformaRepository alvo = AopTestUtils.getUltimateTargetObject(operacoes);
        doReturn(false).when(alvo).registrarAceiteConfirmado(eq(operacao), eq(tenant), eq(localizacao),
                eq(geracao), org.mockito.ArgumentMatchers.anyInt(), isNull(), isNull());

        mvc.perform(post("/plataforma/organizacao/convite/aceite/novo-usuario")
                .secure(true).header("Host", host).param("fluxo", "onboarding").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("operacao", operacao, "subdominio", ambiente("SUBDOMINIO"),
                        "token", ambiente("TOKEN_CONVITE"), "senha", ambiente("SENHA_CONVITE")))))
                .andExpect(status().isNotFound());

        verify(alvo).registrarAceiteConfirmado(eq(operacao), eq(tenant), eq(localizacao),
                eq(geracao), org.mockito.ArgumentMatchers.anyInt(), isNull(), isNull());
        var reciboOriginal = recibo(operacao);

        String caminho = "/plataforma/tenant/" + tenant + "/provisionamentos/" + operacao + "/recuperacao-aceite";
        var recuperacao = json.writeValueAsString(Map.of("geracaoEsperada", geracao, "subdominio", ambiente("SUBDOMINIO")));
        for (int repeticao = 0; repeticao < 2; repeticao++) {
            mvc.perform(post(caminho).secure(true).header("Host", host)
                    .header("Authorization", "Bearer " + ambiente("TOKEN_RECONCILIACAO"))
                    .contentType(MediaType.APPLICATION_JSON).content(recuperacao)).andExpect(status().isOk());
            assertEquals(reciboOriginal, recibo(operacao));
        }
    }

    private static java.time.LocalDateTime recibo(long operacao) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_RECIBO",
                "erpdptonboard[a-z0-9_]{1,48}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT provisionamento_credencial_em FROM convite_organizacao
                        WHERE provisionamento_operacao_id = ? AND aceito_em IS NOT NULL
                        """)) {
            consulta.setLong(1, operacao);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next());
                var instante = linha.getObject(1, java.time.LocalDateTime.class);
                assertTrue(instante != null && !linha.next(), "O aceite deve produzir um único recibo.");
                return instante;
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Não foi possível verificar o recibo isolado.");
        }
    }

    private static String ambiente(String nome) {
        return OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_ONBOARDING_CHECKPOINT_" + nome);
    }

    private static long id(String nome) {
        String valor = ambiente(nome);
        assertTrue(valor.matches("[1-9][0-9]{0,17}"), "Identificador sintético inválido.");
        return Long.parseLong(valor);
    }
}
