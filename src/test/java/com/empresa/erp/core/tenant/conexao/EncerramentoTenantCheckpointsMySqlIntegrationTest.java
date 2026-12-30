package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "DPT_IT_ENCERRAMENTO_CHECKPOINTS", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class EncerramentoTenantCheckpointsMySqlIntegrationTest {

    @Test
    void confirmaRastreabilidadeDaFixtureEncerradaPeloFluxoAutorizado() throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");

        String entrada = OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_ENCERRAMENTO_FIXTURE_TENANT");
        assertTrue(entrada.matches("[1-9][0-9]{0,17}"));
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT t.estado_ciclo_vida, t.acesso_habilitado, e.estado, e.etapa,
                               r.geracao_empresarial, r.confirmado_em IS NOT NULL, e.concluido_em IS NOT NULL,
                               (SELECT COUNT(*) FROM tenant_encerramento_evento a
                                 WHERE a.operacao_id = e.id AND a.tipo = 'CONCLUIDO'),
                               (SELECT COUNT(*) FROM tenant_encerramento_recurso x
                                 WHERE x.operacao_id = e.id AND x.estado = 'RETIRADO'),
                               (SELECT COUNT(*) FROM tenant_encerramento_recurso x
                                 JOIN tenant_encerramento_evento a ON a.operacao_id = x.operacao_id
                                   AND a.revisao_operacao = x.revisao_despacho AND a.tipo = 'RETIRADA_RESERVADA'
                                 WHERE x.operacao_id = e.id AND x.estado = 'RETIRADO'
                                   AND x.estado_despacho = 'CONFIRMADO' AND x.chave_despacho IS NOT NULL
                                   AND x.recibo IS NOT NULL),
                               (SELECT COUNT(*) FROM tenant_encerramento_recurso x WHERE x.operacao_id = e.id
                                 AND (x.estado NOT IN ('RETIRADO', 'PRESERVADO')
                                   OR x.estado_despacho IN ('RESERVADO', 'RECONCILIACAO')))
                        FROM tenant t JOIN tenant_encerramento e ON e.tenant_id = t.id
                        JOIN tenant_revogacao_suspensao r ON r.tenant_id = t.id
                          AND r.revisao_catalogo = e.revisao_suspensao
                        WHERE t.id = ?
                        """)) {
            consulta.setLong(1, Long.parseLong(entrada));
            consulta.setQueryTimeout(5);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next(), "A fixture deve ser preparada e encerrada pelos comandos autorizados.");
                assertEquals("ENCERRADO", linha.getString(1));
                assertFalse(linha.getBoolean(2));
                assertEquals("ENCERRADO", linha.getString(3));
                assertEquals("CONCLUIDO", linha.getString(4));
                assertTrue(linha.getLong(5) > 0);
                assertTrue(linha.getBoolean(6));
                assertTrue(linha.getBoolean(7));
                assertEquals(1, linha.getLong(8));
                assertTrue(linha.getLong(9) > 0, "A fixture deve exercitar ao menos uma retirada autorizada.");
                assertEquals(linha.getLong(9), linha.getLong(10));
                assertEquals(0, linha.getLong(11));
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao conferir os checkpoints da fixture isolada.");
        }
    }
}
