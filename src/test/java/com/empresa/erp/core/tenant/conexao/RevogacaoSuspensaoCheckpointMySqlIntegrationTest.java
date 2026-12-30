package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;

import com.empresa.erp.ApplicationDptIsolado;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = {"app.tenant.isolado.execucao-autorizada=true", "app.tenant.revogacao.habilitada=true",
                "app.tenant.revogacao.cron=-", "app.tenant.provisionamento.acionamento.habilitado=false",
                "app.tenant.provisionamento.fluxo-convite.retencao-cron=-"})
@EnabledIfEnvironmentVariable(named = "DPT_IT_REVOGACAO_INTERRUPCAO_ISOLADA", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class RevogacaoSuspensaoCheckpointMySqlIntegrationTest {

    @Autowired
    private Environment ambiente;
    @Autowired
    private ConfiguracaoRevogacaoSuspensaoIsolada.AcionadorRevogacao acionador;
    @MockitoSpyBean
    private CheckpointRevogacaoSessoesTenant checkpoint;

    @Test
    void retomaAposCommitEmpresarialSemAvancarAGeracaoNovamente() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = Long.parseLong(OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_REVOGACAO_TENANT"));
        var pendentes = checkpoint.pendentes(0);
        assertEquals(1, pendentes.size(), "Use catálogo descartável com uma única pendência.");
        var pendencia = pendentes.get(0);
        assertEquals(tenant, pendencia.destino().tenantId().longValue());
        assertTrue(pendencia.destino().nomeBanco().valor().equals(
                OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_REVOGACAO_AUDITORIA_SCHEMA")));

        long anterior = geracao(tenant, false, null);
        CheckpointRevogacaoSessoesTenant alvo = AopTestUtils.getUltimateTargetObject(checkpoint);
        doThrow(new IllegalStateException("Interrupcao sintetica apos commit empresarial")).doCallRealMethod()
                .when(alvo).confirmar(argThat(recibo -> recibo.tenant() == tenant && recibo.concluido()), argThat(pendencia::corresponde));

        acionador.processar();
        long depois = geracao(tenant, true, pendencia.revisao());
        assertEquals(anterior + 1, depois);
        assertTrue(checkpoint.vigente(pendencia));

        acionador.processar();
        assertEquals(depois, geracao(tenant, true, pendencia.revisao()));
        assertTrue(checkpoint.pendentes(0).isEmpty());
        verify(alvo, times(2)).confirmar(argThat(recibo -> recibo.tenant() == tenant
                && recibo.geracao() == depois && recibo.concluido()), argThat(pendencia::corresponde));
    }

    private static long geracao(long tenant, boolean bloqueada, Long revisao) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_REVOGACAO_AUDITORIA",
                "erpdptonboard[a-z0-9_]{1,48}", true);
                var consulta = conexao.prepareStatement("""
                       SELECT geracao, emissao_bloqueada, revisao_suspensao FROM tenant_seguranca_sessao
                       WHERE id = 1 AND tenant_id = ?
                       """)) {
            consulta.setLong(1, tenant);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next(), "Controle de geração da fixture ausente.");
                assertEquals(bloqueada, linha.getBoolean(2));
                if (revisao != null) {
                    assertEquals(revisao.longValue(), linha.getLong(3));
                }
                return linha.getLong(1);
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha na leitura do controle de geração da fixture.");
        }
    }
}
