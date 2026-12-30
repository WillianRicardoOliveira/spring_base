package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import com.empresa.erp.domain.plataforma.tenant.service.AuditoriaAutoridadesTenant;

import jakarta.servlet.Filter;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.tenant.isolado.execucao-autorizada=false")
@EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_ROLLBACK_AUTORIDADES", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class AutoridadesRollbackMySqlIntegrationTest {

    @Autowired
    private WebApplicationContext contexto;
    @Autowired
    private Environment ambienteAplicacao;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter filtro;
    @MockitoSpyBean
    private AuditoriaAutoridadesTenant auditoria;

    @Test
    void falhaDeAuditoriaDesfazAtribuicaoERetirada() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambienteAplicacao);
        long perfilVazio = id("PERFIL_VAZIO");
        long perfilComOperador = id("PERFIL_OPERADOR");
        long operador = id("OPERADOR");
        assertTrue(perfilVazio != perfilComOperador);
        var antes = consultar(perfilVazio, perfilComOperador, operador);
        assertEquals(new Estado(0, 0, 1, 0), antes);

        String host = ambiente("HOST");
        assertTrue(host.matches("[a-z0-9.-]+"));
        String token = "Bearer " + ambiente("TOKEN");
        AuditoriaAutoridadesTenant alvo = AopTestUtils.getUltimateTargetObject(auditoria);
        doThrow(new IllegalStateException("Falha sintetica de auditoria")).when(alvo)
                .atribuicao(eq(perfilVazio), anyLong(), anyLong());
        doThrow(new IllegalStateException("Falha sintetica de auditoria")).when(alvo)
                .retirada(eq(perfilComOperador), eq(operador), anyLong());

        var mvc = MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build();
        mvc.perform(post("/plataforma/perfil/{id}/autoridades-tenant/PROVISIONAR", perfilVazio)
                .secure(true).header("Host", host).header("Authorization", token)).andExpect(status().isInternalServerError());
        verify(alvo).atribuicao(eq(perfilVazio), anyLong(), anyLong());
        assertEquals(antes, consultar(perfilVazio, perfilComOperador, operador));

        mvc.perform(delete("/plataforma/perfil/{id}/operadores-tenant/{usuario}", perfilComOperador, operador)
                .secure(true).header("Host", host).header("Authorization", token)).andExpect(status().isInternalServerError());
        verify(alvo).retirada(eq(perfilComOperador), eq(operador), anyLong());
        assertEquals(antes, consultar(perfilVazio, perfilComOperador, operador));
    }

    private static Estado consultar(long perfilVazio, long perfilComOperador, long operador) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT (SELECT COUNT(*) FROM perfil_plataforma_permissao WHERE id_perfil_plataforma = ?),
                               (SELECT COUNT(*) FROM tenant_atribuicao_autoridade WHERE perfil_id = ?),
                               (SELECT COUNT(*) FROM usuario_perfil_plataforma
                                WHERE id_perfil_plataforma = ? AND id_usuario = ? AND status = 0),
                               (SELECT COUNT(*) FROM tenant_retirada_operador WHERE perfil_id = ? AND usuario_id = ?)
                        """)) {
            consulta.setLong(1, perfilVazio);
            consulta.setLong(2, perfilVazio);
            consulta.setLong(3, perfilComOperador);
            consulta.setLong(4, operador);
            consulta.setLong(5, perfilComOperador);
            consulta.setLong(6, operador);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next());
                return new Estado(linha.getLong(1), linha.getLong(2), linha.getLong(3), linha.getLong(4));
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao conferir vinculos no catalogo isolado.");
        }
    }

    private static String ambiente(String nome) {
        return OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_ONBOARDING_ROLLBACK_AUTORIDADES_" + nome);
    }

    private static long id(String nome) {
        String valor = ambiente(nome);
        assertTrue(valor.matches("[1-9][0-9]{0,17}"), "Identificador de fixture invalido.");
        return Long.parseLong(valor);
    }

    private record Estado(long permissoes, long atribuicoes, long membrosAtivos, long retiradas) {
    }
}
