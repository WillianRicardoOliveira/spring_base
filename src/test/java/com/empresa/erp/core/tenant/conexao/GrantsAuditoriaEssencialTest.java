package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GrantsAuditoriaEssencialTest {
    private static final String BANCO = "erp_central";
    private static final String CONTA = "runtime@localhost";

    @Test
    void aceitaOsDoisFluxosComTrilhasProtegidasEColumnasRestritas() throws Exception {
        assertTrue(conferir(matriz(), GrantsProvisionamentoTenant.FluxoAuditoria.PROVISIONAMENTO, "NONE", "", CONTA));
        assertTrue(conferir(matriz(), GrantsProvisionamentoTenant.FluxoAuditoria.REVOGACAO, "NONE", "", CONTA));
    }

    @ParameterizedTest
    @ValueSource(strings = {"GRANT UPDATE ON `erp_central`.`tenant_ativacao` TO 'runtime'@'localhost'",
            "GRANT DELETE ON `erp_central`.* TO 'runtime'@'localhost'",
            "GRANT CREATE ON *.* TO 'runtime'@'localhost'",
            "GRANT `papel_auditoria`@`%` TO `runtime`@`localhost`",
            "GRANT SELECT ON `erp_central`.`outra` TO 'runtime'@'localhost'",
            "GRANT DELETE ON `erp_central`.`tenant` TO 'runtime'@'localhost'",
            "GRANT UPDATE (`tenant_id`) ON `erp_central`.`tenant` TO 'runtime'@'localhost'"})
    void rejeitaConcessoesQueContornariamAMatriz(String extra) throws Exception {
        var linhas = new ArrayList<>(matriz());
        linhas.add(extra);
        assertFalse(conferir(linhas, GrantsProvisionamentoTenant.FluxoAuditoria.PROVISIONAMENTO, "NONE", "", CONTA));
    }

    @Test
    void aceitaSomenteAsColunasOperacionaisAutorizadasDeTenant() throws Exception {
        var linhas = matriz().stream().map(linha -> linha.contains("UPDATE (acesso_habilitado)")
                ? linha.replace("UPDATE (acesso_habilitado)", "UPDATE (`acesso_habilitado`, `estado_ciclo_vida`)")
                : linha).toList();
        assertTrue(conferir(linhas, GrantsProvisionamentoTenant.FluxoAuditoria.REVOCACAO, "NONE", "", CONTA));
    }

    @Test
    void rejeitaAtualizacaoForaDasColunasDoCheckpoint() throws Exception {
        var linhas = matriz().stream().map(linha -> linha.contains("geracao_empresarial")
                ? linha.replace("geracao_empresarial", "geracao_empresarial, tenant_id") : linha).toList();
        assertFalse(conferir(linhas, GrantsProvisionamentoTenant.FluxoAuditoria.REVOGACAO, "NONE", "", CONTA));
    }

    @Test
    void rejeitaIdentidadeOuPapeisIncompativeis() throws Exception {
        var fluxo = GrantsProvisionamentoTenant.FluxoAuditoria.REVOGACAO;
        assertFalse(conferir(matriz(), fluxo, "NONE", "", "outro@localhost"));
        assertFalse(conferir(matriz(), fluxo, "papel", "", CONTA));
        assertFalse(conferir(matriz(), fluxo, "NONE", "obrigatorio", CONTA));
    }

    private static boolean conferir(List<String> grants, GrantsProvisionamentoTenant.FluxoAuditoria fluxo,
            String papel, String obrigatorios, String conta) throws Exception {
        var c = mock(Connection.class);
        var q = mock(Statement.class);
        when(c.createStatement()).thenReturn(q);
        var identidade = mock(ResultSet.class);
        when(identidade.next()).thenReturn(true, false);
        when(identidade.getString(1)).thenReturn(BANCO);
        when(identidade.getString(2)).thenReturn(conta);
        when(q.executeQuery("SELECT DATABASE(), CURRENT_USER()")).thenReturn(identidade);
        var papeis = mock(ResultSet.class);
        when(papeis.next()).thenReturn(true, false);
        when(papeis.getString(1)).thenReturn(papel);
        when(papeis.getString(2)).thenReturn(obrigatorios);
        when(q.executeQuery("SELECT CURRENT_ROLE(), @@GLOBAL.mandatory_roles")).thenReturn(papeis);
        var linhas = mock(ResultSet.class);
        var iterador = grants.iterator();
        when(linhas.next()).thenAnswer(i -> iterador.hasNext());
        when(linhas.getString(1)).thenAnswer(i -> iterador.next());
        when(q.executeQuery("SHOW GRANTS")).thenReturn(linhas);
        return GrantsProvisionamentoTenant.auditoriaEssencial(c, BANCO, CONTA, fluxo,
                System.nanoTime() + TimeUnit.SECONDS.toNanos(5));
    }

    private static List<String> matriz() {
        return List.of("GRANT USAGE ON *.* TO 'runtime'@'localhost'",
                grant("tenant", "SELECT, UPDATE (acesso_habilitado)"),
                grant("usuario_login_tentativa_reserva", "SELECT, INSERT, DELETE"),
                grant("tenant_localizacao_registro", "SELECT, INSERT"),
                grant("tenant_provisionamento_evento", "SELECT, INSERT"),
                grant("tenant_ativacao_intencao", "SELECT, INSERT"),
                grant("tenant_ativacao", "SELECT, INSERT"),
                grant("tenant_suspensao", "INSERT"),
                grant("tenant_revogacao_suspensao", "SELECT, INSERT, UPDATE (`geracao_empresarial`, `confirmado_em`)"),
                grant("tenant_reativacao", "SELECT, INSERT, UPDATE (confirmado_em, confirmado_por)"),
                grant("tenant_provisionamento_operacao", "SELECT, INSERT, UPDATE (atualizado_em, encerrado_em, estado, etapa, "
                        + "execucao_expira_em, executor_id, geracao_execucao, prazo_automatico_em, proxima_tentativa_em, "
                        + "tentativas_etapa, ultima_falha_codigo, ultima_falha_em, ultima_tentativa_em)"));
    }

    private static String grant(String tabela, String privilegios) {
        return "GRANT " + privilegios + " ON `erp_central`.`" + tabela + "` TO 'runtime'@'localhost'";
    }
}
