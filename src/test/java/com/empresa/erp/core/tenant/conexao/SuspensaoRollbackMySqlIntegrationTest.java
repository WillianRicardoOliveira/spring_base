package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.domain.plataforma.tenant.service.AuditoriaSuspensaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.AuditoriaFinalEncerramentoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort;

import jakarta.servlet.Filter;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.tenant.isolado.execucao-autorizada=false")
@EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_ROLLBACK_SUSPENSAO", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class SuspensaoRollbackMySqlIntegrationTest {

    @Autowired
    private WebApplicationContext contexto;
    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter filtro;
    @MockitoSpyBean
    private AuditoriaSuspensaoTenant auditoria;
    @MockitoSpyBean
    private AuditoriaFinalEncerramentoTenant auditoriaFinal;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private EvidenciaEncerramentoTenantPort evidencias;

    @Autowired
    private org.springframework.core.env.Environment ambienteAplicacao;

    @org.junit.jupiter.api.BeforeEach
    void validarCatalogo() {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambienteAplicacao);
    }

    @Test
    void falhaDeAuditoriaDesfazEstadoRevisaoEPendenciaDeRevogacao() throws Exception {
        long tenant = Long.parseLong(ambiente("TENANT"));
        assertTrue(tenant > 0);
        String host = ambiente("HOST");
        assertTrue(host.matches("[a-z0-9.-]+"));
        var antes = consultar(tenant);
        assertEquals("ATIVO", antes.estado());
        assertTrue(antes.acesso());
        AuditoriaSuspensaoTenant alvo = AopTestUtils.getUltimateTargetObject(auditoria);
        doThrow(new IllegalStateException("Falha sintetica na auditoria")).when(alvo).registrar(eq(tenant), anyLong());

        MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build()
                .perform(post("/plataforma/tenant/{tenantId}/suspensao", tenant).secure(true).header("Host", host)
                        .header("Authorization", "Bearer " + ambiente("TOKEN")))
                .andExpect(status().isInternalServerError());

        verify(alvo).registrar(eq(tenant), anyLong());
        assertEquals(antes, consultar(tenant));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_ROLLBACK_ENCERRAMENTO", matches = "true")
    void falhaDeAuditoriaDesfazAdmissaoDoEncerramento() throws Exception {
        long tenant = Long.parseLong(ambiente("ENCERRAMENTO_TENANT"));
        assertTrue(tenant > 0);
        String host = ambiente("HOST");
        assertTrue(host.matches("[a-z0-9.-]+"));
        var antes = consultar(tenant);
        assertEquals("ATIVO", antes.estado());
        var auditor = AopTestUtils.<AuditoriaSuspensaoTenant>getUltimateTargetObject(auditoria);
        doThrow(new IllegalStateException("Falha sintetica na auditoria")).when(auditor).registrar(eq(tenant), anyLong());

        MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build()
                .perform(post("/plataforma/tenant/{tenant}/encerramento", tenant).secure(true).header("Host", host)
                        .header("Authorization", "Bearer " + ambiente("ENCERRAMENTO_TOKEN"))
                        .header("Idempotency-Key", "fixture-rollback-encerramento"))
                .andExpect(status().isInternalServerError());

        verify(auditor).registrar(eq(tenant), anyLong());
        assertEquals(antes, consultar(tenant));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_ROLLBACK_ENCERRAMENTO_FINAL", matches = "true")
    void falhaDaAuditoriaFinalReverteConclusaoCheckpointsERevisao() throws Exception {
        long tenant = Long.parseLong(ambiente("ENCERRAMENTO_FINAL_TENANT"));
        long revisao = Long.parseLong(ambiente("ENCERRAMENTO_FINAL_REVISAO"));
        assertTrue(tenant > 0 && revisao > 0);
        var estado = consultar(tenant);
        var antes = consultarOperacao(tenant);
        assertEquals("EM_ENCERRAMENTO", estado.estado());
        assertEquals(revisao, antes.revisao());
        assertEquals("RETIRAR_RECURSOS", antes.etapa());

        org.mockito.Mockito.when(evidencias.verificar(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(chamada -> {
                    EvidenciaEncerramentoTenantPort.Alvo alvo = chamada.getArgument(0);
                    var recurso = new EvidenciaEncerramentoTenantPort.Recurso(
                            EvidenciaEncerramentoTenantPort.Tipo.INTEGRACAO, "fixture-integracao",
                            EvidenciaEncerramentoTenantPort.Situacao.PRESERVADO, "a".repeat(64));
                    return new EvidenciaEncerramentoTenantPort.Evidencia(
                            alvo, true, true, true, java.util.List.of(recurso));
                });
        var auditor = AopTestUtils.<AuditoriaFinalEncerramentoTenant>getUltimateTargetObject(auditoriaFinal);
        doThrow(new IllegalStateException("Falha sintetica na auditoria final"))
                .when(auditor).registrar(eq(antes.id()), eq(revisao + 1), anyLong());

        MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build()
                .perform(post("/plataforma/tenant/{tenant}/encerramento/revisoes/{revisao}/reconciliacao", tenant, revisao)
                        .secure(true).header("Host", ambiente("HOST"))
                        .header("Authorization", "Bearer " + ambiente("ENCERRAMENTO_TOKEN")))
                .andExpect(status().isInternalServerError());

        verify(auditor).registrar(eq(antes.id()), eq(revisao + 1), anyLong());
        assertEquals(estado, consultar(tenant));
        assertEquals(antes, consultarOperacao(tenant));
    }

    private static Operacao consultarOperacao(long tenant) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT e.id, e.revisao_operacao, e.estado, e.etapa, (e.concluido_em IS NOT NULL),
                            (SELECT COUNT(*) FROM tenant_encerramento_evento WHERE operacao_id = e.id),
                            (SELECT COUNT(*) FROM tenant_encerramento_recurso WHERE operacao_id = e.id)
                        FROM tenant_encerramento e WHERE e.tenant_id = ?
                        """)) {
            consulta.setLong(1, tenant);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next());
                return new Operacao(linha.getLong(1), linha.getLong(2), linha.getString(3), linha.getString(4),
                        linha.getBoolean(5), linha.getLong(6), linha.getLong(7));
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao ler estado do encerramento da fixture.");
        }
    }

    private record Operacao(long id, long revisao, String estado, String etapa, boolean concluida,
            long eventos, long recursos) {
    }

    private static Estado consultar(long tenant) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT estado_ciclo_vida, acesso_habilitado, revisao_catalogo,
                            (SELECT COUNT(*) FROM tenant_suspensao WHERE tenant_id = t.id),
                            (SELECT COUNT(*) FROM tenant_revogacao_suspensao WHERE tenant_id = t.id),
                            (SELECT COUNT(*) FROM tenant_encerramento WHERE tenant_id = t.id)
                        FROM tenant t WHERE t.id = ?
                        """)) {
            consulta.setLong(1, tenant);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next());
                return new Estado(linha.getString(1), linha.getBoolean(2), linha.getLong(3),
                        linha.getLong(4), linha.getLong(5), linha.getLong(6));
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao ler estado da fixture.");
        }
    }

    private static String ambiente(String nome) {
        return OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_ONBOARDING_ROLLBACK_" + nome);
    }

    private record Estado(String estado, boolean acesso, long revisao, long auditorias, long pendencias, long encerramentos) {
    }
}
