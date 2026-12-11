package com.empresa.erp.core.tenant.conexao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Confere a lista exata de grants simples por tabela, sem roles ou privilégios cumulativos. */
public final class GrantsProvisionamentoTenant {
    private static final Pattern GRANT = Pattern.compile("GRANT ([A-Z, a-z0-9_`()]+) ON `([a-z0-9_]+)`\\.`([a-z0-9_]+)` TO .+");

    private GrantsProvisionamentoTenant() {
    }

    static boolean iguais(Connection conexao, String banco, Map<String, Set<String>> esperados, long expira)
            throws SQLException {
        return conferir(conexao, banco, esperados, expira);
    }

    static boolean somenteLeitura(Connection conexao, String banco, long expira) throws SQLException {
        return conferir(conexao, banco, null, expira);
    }

    static boolean leituraEvolucao(Connection conexao, String banco, Set<String> tabelasAprovadas, long expira)
            throws SQLException {
        if (tabelasAprovadas == null || !tabelasAprovadas.contains("flyway_schema_history")) {
            return false;
        }
        Map<String, Set<String>> matriz = new HashMap<>();
        for (String tabela : tabelasAprovadas) {
            if (tabela == null || !tabela.matches("[a-z0-9_]{1,64}")) {
                return false;
            }
            matriz.put(tabela, Set.of("SELECT"));
        }
        return iguais(conexao, banco, matriz, expira);
    }

    public enum FluxoAuditoria { PROVISIONAMENTO, REVOGACAO }

    private static final Set<String> ACRESCIMO = Set.of("SELECT", "INSERT");
    private static final Set<String> TRILHAS_IMUTAVEIS = Set.of("tenant_localizacao_registro",
            "tenant_provisionamento_evento", "tenant_ativacao_intencao", "tenant_ativacao", "tenant_suspensao",
            "tenant_atribuicao_autoridade", "tenant_associacao_operador", "tenant_retirada_operador",
            "tenant_encerramento_evento", "tenant_manutencao_evento", "tenant_auditoria_consulta_evento",
            "tenant_auditoria_preservacao_evento", "tenant_auditoria_escopo_evento");
    private static final Map<String, Set<String>> TABELAS_OPERACIONAIS = Map.of(
            "tenant", Set.of("SELECT", "UPDATE (acesso_habilitado)", "UPDATE (estado_ciclo_vida)",
                    "UPDATE (acesso_habilitado, estado_ciclo_vida)"),
            "usuario_login_tentativa_reserva", Set.of("SELECT", "INSERT", "DELETE"));
    private static final Map<String, Set<String>> CHECKPOINTS = Map.of(
            "tenant_provisionamento_operacao", Set.of("SELECT", "INSERT",
                    "UPDATE (atualizado_em, encerrado_em, estado, etapa, execucao_expira_em, executor_id, geracao_execucao, "
                    + "prazo_automatico_em, proxima_tentativa_em, tentativas_etapa, ultima_falha_codigo, ultima_falha_em, ultima_tentativa_em)"),
            "tenant_revogacao_suspensao", Set.of("SELECT", "INSERT", "UPDATE (confirmado_em, geracao_empresarial)"),
            "tenant_reativacao", Set.of("SELECT", "INSERT", "UPDATE (confirmado_em, confirmado_por)"));

    /** Usado exclusivamente antes da composição dos acionadores explícitos. */
    public static void exigirAuditoriaEssencial(javax.sql.DataSource central,
            org.springframework.core.env.Environment ambiente, FluxoAuditoria fluxo) {
        String banco = ambiente.getProperty("app.tenant.auditoria.runtime-schema");
        String conta = ambiente.getProperty("app.tenant.auditoria.runtime-conta");
        long expira = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        try (var conexao = central.getConnection()) {
            if (auditoriaEssencial(conexao, banco, conta, fluxo, expira)) {
                return;
            }
        } catch (SQLException | RuntimeException falha) {
            throw auditoriaIncompativel();
        }
        throw auditoriaIncompativel();
    }

    private static IllegalStateException auditoriaIncompativel() {
        return new IllegalStateException("Privilégios do runtime central incompatíveis com a auditoria essencial.");
    }

    static boolean auditoriaEssencial(Connection conexao, String banco, String conta, FluxoAuditoria fluxo, long expira)
            throws SQLException {
        if (banco == null || !banco.matches("[a-z0-9_]{1,64}") || conta == null
                || !conta.matches("[A-Za-z0-9_-]{1,32}@[A-Za-z0-9.:%_-]{1,255}") || fluxo == null) {
            return false;
        }
        try (var consulta = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            try (var linha = consulta.executeQuery("SELECT DATABASE(), CURRENT_USER()")) {
                if (!linha.next() || !banco.equals(linha.getString(1))
                        || !conta.equals(linha.getString(2)) || linha.next()) {
                    return false;
                }
            }
        }
        var efetivos = lerGrants(conexao, banco, expira);
        if (efetivos == null || !matrizAuditoriaCompativel(efetivos, fluxo)) {
            return false;
        }
        return expira - System.nanoTime() > 0;
    }

    private static boolean matrizAuditoriaCompativel(Map<String, Set<String>> efetivos, FluxoAuditoria fluxo) {
        for (var item : efetivos.entrySet()) {
            if (TRILHAS_IMUTAVEIS.contains(item.getKey())) {
                if (!ACRESCIMO.containsAll(item.getValue())) {
                    return false;
                }
            } else if (CHECKPOINTS.containsKey(item.getKey())) {
                if (!CHECKPOINTS.get(item.getKey()).containsAll(item.getValue())) {
                    return false;
                }
            } else if (TABELAS_OPERACIONAIS.containsKey(item.getKey())) {
                if (!TABELAS_OPERACIONAIS.get(item.getKey()).containsAll(item.getValue())) {
                    return false;
                }
            } else {
                // Tabela sem classificação explícita não pode receber privilégios do runtime.
                return false;
            }
        }
        if (fluxo == FluxoAuditoria.PROVISIONAMENTO) {
            return Set.of("tenant_localizacao_registro", "tenant_provisionamento_evento",
                            "tenant_ativacao_intencao", "tenant_ativacao")
                    .stream().allMatch(tabela -> efetivos.getOrDefault(tabela, Set.of()).containsAll(ACRESCIMO))
                    && CHECKPOINTS.get("tenant_provisionamento_operacao").equals(efetivos.get("tenant_provisionamento_operacao"));
        }
        return efetivos.getOrDefault("tenant_suspensao", Set.of()).contains("INSERT")
                && CHECKPOINTS.get("tenant_revogacao_suspensao").equals(efetivos.get("tenant_revogacao_suspensao"))
                && CHECKPOINTS.get("tenant_reativacao").equals(efetivos.get("tenant_reativacao"));
    }

    private static boolean conferir(Connection conexao, String banco, Map<String, Set<String>> esperados, long expira)
            throws SQLException {
        var efetivos = lerGrants(conexao, banco, expira);
        return efetivos != null && (esperados != null ? efetivos.equals(esperados)
                : Set.of("usuario_organizacao", "tenant_recibo_alteracao_seguranca", "flyway_schema_history")
                        .stream().allMatch(efetivos::containsKey)
                        && efetivos.values().stream().allMatch(Set.of("SELECT")::equals));
    }

    private static Map<String, Set<String>> lerGrants(Connection conexao, String banco, long expira)
            throws SQLException {
        try (var consulta = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            try (var linha = consulta.executeQuery("SELECT CURRENT_ROLE(), @@GLOBAL.mandatory_roles")) {
                if (!linha.next() || !"NONE".equals(linha.getString(1)) || !"".equals(linha.getString(2))) {
                    return null;
                }
            }
        }
        Map<String, Set<String>> efetivos = new HashMap<>();
        try (var comando = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
            try (var grant = comando.executeQuery("SHOW GRANTS")) {
                while (grant.next()) {
                    String linha = grant.getString(1);
                    if (linha == null || linha.contains(" WITH ")) {
                        return null;
                    }
                    if (linha.startsWith("GRANT USAGE ON *.* TO ")) {
                        continue;
                    }
                    var partes = GRANT.matcher(linha);
                    if (!partes.matches() || !banco.equals(partes.group(2))
                            || efetivos.putIfAbsent(partes.group(3), privilegios(partes.group(1))) != null) {
                        return null;
                    }
                }
            }
        }
        return efetivos;
    }

    static boolean escritaGeracaoRecuperacao(Connection conexao, String banco, long expira) throws SQLException {
        return iguais(conexao, banco, Map.of("tenant_seguranca_sessao",
                Set.of("SELECT", "UPDATE (emissao_bloqueada, geracao)")), expira);
    }

    private static Set<String> privilegios(String lista) {
        var resultado = new java.util.HashSet<String>();
        for (String item : lista.split(", (?![^()]*\\))")) {
            if (item.startsWith("UPDATE (") && item.endsWith(")")) {
                var colunas = item.substring(8, item.length() - 1).replace("`", "").split(", ");
                java.util.Arrays.sort(colunas);
                item = "UPDATE (" + String.join(", ", colunas) + ")";
            }
            if (!resultado.add(item)) {
                throw new IllegalArgumentException("Grant duplicado.");
            }
        }
        return resultado;
    }
}
