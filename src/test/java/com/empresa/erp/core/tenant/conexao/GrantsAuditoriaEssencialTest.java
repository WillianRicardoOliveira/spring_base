package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.env.MockEnvironment;

import com.empresa.erp.core.tenant.conexao.GrantsProvisionamentoTenant.FluxoAuditoria;

class GrantsAuditoriaEssencialTest {
    private static final String BANCO = "erp_central";
    private static final String CONTA = "runtime@localhost";

    private static final String USAGE = "GRANT USAGE ON *.* TO 'runtime'@'localhost'";
    private static final String ATUALIZACAO_OPERACAO = "UPDATE (atualizado_em, encerrado_em, estado, etapa, "
            + "execucao_expira_em, executor_id, geracao_execucao, prazo_automatico_em, proxima_tentativa_em, "
            + "tentativas_etapa, ultima_falha_codigo, ultima_falha_em, ultima_tentativa_em)";
    private static final String ATUALIZACAO_REVOGACAO = "UPDATE (`geracao_empresarial`, `confirmado_em`)";

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void aceitaSomenteAMatrizDoProprioFluxo(FluxoAuditoria fluxo) throws Exception {
        assertTrue(conferir(matriz(fluxo), fluxo));
        var outro = fluxo == FluxoAuditoria.PROVISIONAMENTO
                ? FluxoAuditoria.REVOGACAO : FluxoAuditoria.PROVISIONAMENTO;
        assertFalse(conferir(matriz(outro), fluxo));

        var uniao = matriz(FluxoAuditoria.REVOGACAO);
        uniao.set(uniao.indexOf(grant("tenant_provisionamento_operacao", "SELECT")),
                grant("tenant_provisionamento_operacao", "SELECT, " + ATUALIZACAO_OPERACAO));
        uniao.set(uniao.indexOf(grant("tenant_provisionamento_evento", "SELECT")),
                grant("tenant_provisionamento_evento", "SELECT, INSERT"));
        assertFalse(conferir(uniao, fluxo));
    }

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void exigeTodasAsTabelasEOperacoes(FluxoAuditoria fluxo) throws Exception {
        assertFalse(conferir(List.of(), fluxo));
        assertFalse(conferir(List.of(USAGE), fluxo));
        var linhas = matriz(fluxo);
        linhas.remove(USAGE);
        assertTrue(conferir(linhas, fluxo));
        for (String linha : linhas) {
            var incompleta = new ArrayList<>(linhas);
            incompleta.remove(linha);
            assertFalse(conferir(incompleta, fluxo), linha);
            if (linha.startsWith("GRANT SELECT, ")) {
                incompleta.add(linha.replace("SELECT, ", ""));
                assertFalse(conferir(incompleta, fluxo), linha);
                incompleta.set(incompleta.size() - 1, "GRANT SELECT" + linha.substring(linha.indexOf(" ON ")));
                assertFalse(conferir(incompleta, fluxo), linha);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void rejeitaOperacoesExcedentesNaPropriaConcessao(FluxoAuditoria fluxo) throws Exception {
        for (String linha : matriz(fluxo)) {
            if (linha.equals(USAGE)) {
                continue;
            }
            for (String extra : List.of("SELECT", "INSERT", "UPDATE", "DELETE", "UPDATE (acesso_habilitado)")) {
                if (linha.contains(extra + " ON ") || linha.contains(extra + ", ")) {
                    continue;
                }
                var linhas = matriz(fluxo);
                linhas.set(linhas.indexOf(linha), linha.replace(" ON ", ", " + extra + " ON "));
                assertFalse(conferir(linhas, fluxo), linha + " + " + extra);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void preservaColunasExatasDoCheckpoint(FluxoAuditoria fluxo) throws Exception {
        String atualizacao = fluxo == FluxoAuditoria.PROVISIONAMENTO
                ? ATUALIZACAO_OPERACAO : ATUALIZACAO_REVOGACAO;
        for (String invalida : List.of("UPDATE", atualizacao.replace(")", ", tenant_id)"),
                atualizacao.replaceFirst("\\([^,]+, ", "("))) {
            var linhas = matriz(fluxo).stream().map(l -> l.replace(atualizacao, invalida)).toList();
            assertFalse(conferir(linhas, fluxo), invalida);
        }
    }

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void rejeitaConcessoesForaDoEscopo(FluxoAuditoria fluxo) throws Exception {
        for (String extra : List.of("GRANT DELETE ON `erp_central`.* TO 'runtime'@'localhost'",
                "GRANT CREATE ON *.* TO 'runtime'@'localhost'",
                "GRANT `papel_auditoria`@`%` TO `runtime`@`localhost`",
                "GRANT SELECT ON `erp_tenant_a`.`usuario` TO 'runtime'@'localhost'",
                grant("flyway_schema_history", "SELECT"), grant("tenant_cadastro_evento", "INSERT"),
                grant("usuario_login_tentativa_reserva", "SELECT, INSERT, DELETE"),
                grant("tenant_suspensao", "INSERT"), grant("tenant_localizacao_registro", "SELECT, INSERT"),
                grant("tenant_ativacao_intencao", "SELECT, INSERT"), grant("tenant", "SELECT"), "GRANT INVALIDO")) {
            var linhas = matriz(fluxo);
            linhas.add(extra);
            assertFalse(conferir(linhas, fluxo), extra);
        }
        var linhas = matriz(fluxo);
        linhas.set(1, linhas.get(1) + " WITH GRANT OPTION");
        assertFalse(conferir(linhas, fluxo));
    }

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void rejeitaIdentidadeBancoOuPapeisIncompativeis(FluxoAuditoria fluxo) throws Exception {
        var linhas = matriz(fluxo);
        assertFalse(conferir(linhas, fluxo, "NONE", "", "outro@localhost", BANCO));
        assertFalse(conferir(linhas, fluxo, "NONE", "", CONTA, "erp_tenant_a"));
        assertFalse(conferir(linhas, fluxo, "papel", "", CONTA, BANCO));
        assertFalse(conferir(linhas, fluxo, "NONE", "obrigatorio", CONTA, BANCO));
    }

    @Test
    void rejeitaFluxoAusenteEPrazoEsgotadoAntesDaConsulta() throws Exception {
        var conexao = mock(Connection.class);
        assertFalse(GrantsProvisionamentoTenant.auditoriaEssencial(conexao, BANCO, CONTA, null,
                System.nanoTime() + TimeUnit.SECONDS.toNanos(5)));
        var consulta = mock(Statement.class);
        when(conexao.createStatement()).thenReturn(consulta);
        assertThrows(IllegalStateException.class, () -> GrantsProvisionamentoTenant.auditoriaEssencial(
                conexao, BANCO, CONTA, FluxoAuditoria.REVOGACAO, System.nanoTime() - 1));
        verify(consulta, never()).executeQuery(anyString());
    }

    @Test
    void bloqueiaAcionamentoQuandoFalhaAConexao() throws Exception {
        var fonte = mock(DataSource.class);
        when(fonte.getConnection()).thenThrow(new SQLException("detalhe interno"));
        var ambiente = new MockEnvironment()
                .withProperty("app.tenant.auditoria.runtime-schema", BANCO)
                .withProperty("app.tenant.auditoria.runtime-conta", CONTA);
        var falha = assertThrows(IllegalStateException.class, () ->
                GrantsProvisionamentoTenant.exigirAuditoriaEssencial(fonte, ambiente, FluxoAuditoria.PROVISIONAMENTO));
        assertFalse(falha.getMessage().contains("detalhe interno"));
    }

    private static boolean conferir(List<String> grants, FluxoAuditoria fluxo) throws Exception {
        return conferir(grants, fluxo, "NONE", "", CONTA, BANCO);
    }

    private static boolean conferir(List<String> grants, FluxoAuditoria fluxo,
            String papel, String obrigatorios, String conta, String banco) throws Exception {
        var c = mock(Connection.class);
        var q = mock(Statement.class);
        when(c.createStatement()).thenReturn(q);
        var identidade = mock(ResultSet.class);
        when(identidade.next()).thenReturn(true, false);
        when(identidade.getString(1)).thenReturn(banco);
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

    private static List<String> matriz(FluxoAuditoria fluxo) {
        var linhas = new ArrayList<>(List.of(USAGE, grant("tenant", "SELECT"),
                grant("servidor_banco", "SELECT"), grant("localizacao_banco_tenant", "SELECT")));
        switch (fluxo) {
            case PROVISIONAMENTO -> {
                linhas.add(grant("tenant_provisionamento_evento", "SELECT, INSERT"));
                linhas.add(grant("tenant_provisionamento_operacao", "SELECT, " + ATUALIZACAO_OPERACAO));
            }
            case REVOGACAO -> {
                linhas.add(grant("tenant_provisionamento_operacao", "SELECT"));
                linhas.add(grant("tenant_provisionamento_evento", "SELECT"));
                linhas.add(grant("tenant_ativacao", "SELECT"));
                linhas.add(grant("tenant_reativacao", "SELECT"));
                linhas.add(grant("tenant_revogacao_suspensao", "SELECT, " + ATUALIZACAO_REVOGACAO));
                linhas.add(grant("tenant_encerramento", "SELECT, UPDATE"));
                linhas.add(grant("tenant_encerramento_evento", "INSERT"));
            }
        }
        return linhas;
    }

    private static String grant(String tabela, String privilegios) {
        return "GRANT " + privilegios + " ON `erp_central`.`" + tabela + "` TO 'runtime'@'localhost'";
    }
}
