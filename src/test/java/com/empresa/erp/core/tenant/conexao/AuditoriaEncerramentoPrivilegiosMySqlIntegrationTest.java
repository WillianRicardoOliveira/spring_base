package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

class AuditoriaEncerramentoPrivilegiosMySqlIntegrationTest {

    private static final Set<String> TABELAS = Set.of("tenant_encerramento_evento", "tenant_suspensao",
            "tenant_provisionamento_evento", "tenant_atribuicao_autoridade",
            "tenant_associacao_operador", "tenant_retirada_operador",
            "tenant_manutencao_evento", "tenant_guarda_adocao", "tenant_exportacao_evento", "tenant_revogacao_desfecho",
            "tenant_ativacao", "tenant_ativacao_intencao", "tenant_localizacao_registro",
            "tenant_auditoria_consulta_evento", "tenant_auditoria_preservacao_evento", "tenant_auditoria_escopo_evento");
    private static final Set<String> LEITURA_OPERACIONAL = Set.of("tenant_provisionamento_evento",
            "tenant_atribuicao_autoridade", "tenant_associacao_operador", "tenant_retirada_operador",
            "tenant_manutencao_evento", "tenant_guarda_adocao", "tenant_revogacao_desfecho",
            "tenant_ativacao", "tenant_ativacao_intencao", "tenant_localizacao_registro",
            "tenant_auditoria_consulta_evento", "tenant_auditoria_preservacao_evento", "tenant_auditoria_escopo_evento");
    private static final Pattern TABELA = Pattern.compile(
            "GRANT (.+) ON `([a-z0-9_]+)`\\.`([a-z0-9_]+)` TO .+");

    @Test
    @org.junit.jupiter.api.Tag("integracao-externa")
    @EnabledIfEnvironmentVariable(named = "DPT_IT_AUDITORIA_APPEND_ONLY", matches = "true")
    void identidadeCentralTemInsercaoSemPrivilegiosDeAdulteracao() throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");

        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_AUDITORIA_CENTRAL_APLICACAO",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var comando = conexao.createStatement()) {
            comando.setQueryTimeout(5);
            comando.execute("SET ROLE ALL");
            try (var papéis = comando.executeQuery("SELECT CURRENT_ROLE(), @@GLOBAL.mandatory_roles")) {
                assertTrue(papéis.next() && "NONE".equals(papéis.getString(1))
                        && "".equals(papéis.getString(2)), "A identidade de auditoria exige grants diretos sem papéis.");
            }
            var grants = new java.util.ArrayList<String>();
            try (var linhas = comando.executeQuery("SHOW GRANTS")) {
                while (linhas.next()) {
                    grants.add(linhas.getString(1));
                }
            }
            assertTrue(protegidos(grants, conexao.getCatalog()), "Privilégios efetivos de auditoria incompatíveis.");
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha na consulta de privilégios da fixture isolada.");
        }
    }

    @Test
    void rejeitaConcessoesExcessivasMesmoComAListaValidaPresente() {
        String conta = " TO `fixture`@`localhost`";
        String banco = "erp_fixture";
        var grants = new java.util.ArrayList<String>();
        grants.add("GRANT USAGE ON *.*" + conta);
        TABELAS.stream().sorted().forEach(tabela -> grants.add("GRANT " + (LEITURA_OPERACIONAL.contains(tabela) ? "SELECT, INSERT" : "INSERT") + " ON `" + banco + "`.`" + tabela + "`" + conta));
        grants.add("GRANT SELECT, INSERT, UPDATE (`confirmado_em`, `confirmado_por`) ON `erp_fixture`.`tenant_reativacao`" + conta);
        assertTrue(protegidos(grants, banco));
        for (String excessivo : List.of("GRANT UPDATE ON *.*" + conta,
                "GRANT DELETE ON `erp_fixture`.*" + conta,
                "GRANT SELECT ON `erp_fixture`.`tenant_exportacao_evento`" + conta,
                "GRANT ALTER ON `erp_fixture`.`tenant_ativacao`" + conta,
                "GRANT UPDATE (resultado) ON `erp_fixture`.`tenant_auditoria_consulta_evento`" + conta,
                "GRANT DELETE ON `erp_fixture`.`tenant_auditoria_preservacao_evento`" + conta,
                "GRANT UPDATE (valido_ate) ON `erp_fixture`.`tenant_auditoria_escopo_evento`" + conta,
                "GRANT DELETE ON `erp_fixture`.`tenant_auditoria_escopo_evento`" + conta,
                "GRANT TRIGGER ON `erp_fixture`.`tenant_ativacao_intencao`" + conta,
                "GRANT UPDATE (`ocorrido_em`) ON `erp_fixture`.`tenant_manutencao_evento`" + conta,
                "GRANT DELETE ON `erp_fixture`.`tenant_revogacao_desfecho`" + conta,
                "GRANT UPDATE (evidencia_sha256) ON `erp_fixture`.`tenant_revogacao_desfecho`" + conta,
                "GRANT INSERT ON `erp_fixture`.`tenant_revogacao_desfecho`" + conta + " WITH GRANT OPTION",
                "GRANT `escrita_ampla`@`localhost`" + conta)) {
            var ampliados = new java.util.ArrayList<>(grants);
            ampliados.add(excessivo);
            org.junit.jupiter.api.Assertions.assertFalse(protegidos(ampliados, banco));
        }
    }

    @Test
    @org.junit.jupiter.api.Tag("integracao-externa")
    @EnabledIfEnvironmentVariable(named = "DPT_IT_AUDITORIA_LEITURA_ISOLADA", matches = "true")
    void identidadeDeConsultaDaFixtureTemSomenteLeituraNasTrilhasDesignadas() throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");

        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_AUDITORIA_CENTRAL_CONSULTA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var comando = conexao.createStatement()) {
            comando.setQueryTimeout(5);
            comando.execute("SET ROLE ALL");
            try (var papeis = comando.executeQuery("SELECT CURRENT_ROLE(), @@GLOBAL.mandatory_roles")) {
                assertTrue(papeis.next() && "NONE".equals(papeis.getString(1)) && "".equals(papeis.getString(2)));
            }
            var grants = new java.util.ArrayList<String>();
            try (var linhas = comando.executeQuery("SHOW GRANTS")) {
                while (linhas.next()) {
                    grants.add(linhas.getString(1));
                }
            }
            assertTrue(somenteConsulta(grants, conexao.getCatalog()));
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao conferir a identidade isolada de consulta.");
        }
    }

    @Test
    void consultaIsoladaRejeitaEscritaMesmoNaTrilhaDesignada() {
        String tabela = " ON `erp_fixture`.`tenant_manutencao_evento` TO `consulta`@`localhost`";
        assertTrue(somenteConsulta(List.of("GRANT SELECT" + tabela), "erp_fixture"));
        org.junit.jupiter.api.Assertions.assertFalse(
                somenteConsulta(List.of("GRANT SELECT, DELETE" + tabela), "erp_fixture"));
    }

    private static boolean somenteConsulta(List<String> grants, String banco) {
        var leitura = new HashSet<String>();
        for (String grant : grants) {
            if (grant == null || grant.contains(" WITH ")) {
                return false;
            }
            if (grant.startsWith("GRANT USAGE ON *.* TO ")) {
                continue;
            }
            var tabela = TABELA.matcher(grant);
            if (!tabela.matches() || !banco.equals(tabela.group(2))
                    || !"SELECT".equals(tabela.group(1)) || !TABELAS.contains(tabela.group(3))
                    || !leitura.add(tabela.group(3))) {
                return false;
            }
        }
        return !leitura.isEmpty();
    }

    @Test
    @org.junit.jupiter.api.Tag("integracao-externa")
    @EnabledIfEnvironmentVariable(named = "DPT_IT_AUDITORIA_RECIBOS_EMPRESARIAIS", matches = "true")
    void contaEmpresarialPreservaRecibosContraAdulteracao() throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");

        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_AUDITORIA_EMPRESA_APLICACAO",
                "erpdpttenantfixture[a-z0-9_]{1,37}", true);
                var comando = conexao.createStatement()) {
            comando.setQueryTimeout(5);
            comando.execute("SET ROLE ALL");
            try (var papeis = comando.executeQuery("SELECT CURRENT_ROLE(), @@GLOBAL.mandatory_roles")) {
                assertTrue(papeis.next() && "NONE".equals(papeis.getString(1)) && "".equals(papeis.getString(2)));
            }
            var grants = new java.util.ArrayList<String>();
            try (var linhas = comando.executeQuery("SHOW GRANTS")) {
                while (linhas.next()) {
                    grants.add(linhas.getString(1));
                }
            }
            assertTrue(recibosProtegidos(grants, conexao.getCatalog()));
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao conferir os recibos da fixture empresarial.");
        }
    }

    @Test
    void recibosNaoAceitamMutacaoPorColunaNemConcessaoGlobal() {
        String banco = "erp_fixture";
        String alvo = " ON `erp_fixture`.`tenant_recibo_revogacao_sessao` TO `runtime`@`localhost`";
        String outro = " ON `erp_fixture`.`tenant_recibo_alteracao_seguranca` TO `runtime`@`localhost`";
        var grants = List.of("GRANT SELECT, INSERT" + alvo, "GRANT SELECT, INSERT" + outro);
        assertTrue(recibosProtegidos(grants, banco));
        for (String excessivo : List.of("GRANT UPDATE (recibo_sha256)" + alvo, "GRANT TRIGGER" + outro,
                "GRANT DELETE ON *.* TO `runtime`@`localhost`")) {
            var ampliados = new java.util.ArrayList<>(grants);
            ampliados.add(excessivo);
            org.junit.jupiter.api.Assertions.assertFalse(recibosProtegidos(ampliados, banco));
        }
    }

    private static boolean recibosProtegidos(List<String> grants, String banco) {
        var tabelas = Set.of("tenant_recibo_revogacao_sessao", "tenant_recibo_alteracao_seguranca");
        var conferidas = new HashSet<String>();
        for (String grant : grants) {
            if (grant == null || grant.contains(" WITH ")) {
                return false;
            }
            if (grant.startsWith("GRANT USAGE ON *.* TO ")) {
                continue;
            }
            var tabela = TABELA.matcher(grant);
            if (!tabela.matches() || !banco.equals(tabela.group(2))) {
                return false;
            }
            if (tabelas.contains(tabela.group(3))
                    && (!Set.of("SELECT", "INSERT").equals(Set.copyOf(List.of(tabela.group(1).split(", "))))
                            || !conferidas.add(tabela.group(3)))) {
                return false;
            }
        }
        return conferidas.equals(tabelas);
    }

    static boolean protegidos(List<String> grants, String banco) {
        var insercao = new HashSet<String>();
        var leitura = new HashSet<String>();
        var colunasReativacao = new HashSet<String>();
        var privilegiosReativacao = new HashSet<String>();
        for (String grant : grants) {
            if (grant == null || grant.contains(" WITH ")) {
                return false;
            }
            if (grant.startsWith("GRANT USAGE ON *.* TO ")) {
                continue;
            }
            var tabela = TABELA.matcher(grant);
            if (!tabela.matches() || !banco.equals(tabela.group(2))) {
                return false;
            }
            String nome = tabela.group(3);
            if ("tenant_reativacao".equals(nome)) {
                for (String privilegio : tabela.group(1).split(", (?![^()]*\\))")) {
                    if ("SELECT".equals(privilegio) || "INSERT".equals(privilegio)) {
                        privilegiosReativacao.add(privilegio);
                    } else if (privilegio.replace("`", "").matches("UPDATE \\([a-z_]+(, [a-z_]+)*\\)")) {
                        String lista = privilegio.substring(8, privilegio.length() - 1).replace("`", "");
                        colunasReativacao.addAll(List.of(lista.split(", ")));
                    } else {
                        return false;
                    }
                }
            }
            if (TABELAS.contains(nome)) {
                for (String privilegio : tabela.group(1).split(", ")) {
                    if (!"INSERT".equals(privilegio) && !("SELECT".equals(privilegio) && LEITURA_OPERACIONAL.contains(nome))) {
                        return false;
                    }
                    if ("INSERT".equals(privilegio)) {
                        insercao.add(nome);
                    } else {
                        leitura.add(nome);
                    }
                }
            }
        }
        return insercao.equals(TABELAS) && leitura.equals(LEITURA_OPERACIONAL)
                && privilegiosReativacao.equals(Set.of("SELECT", "INSERT"))
                && colunasReativacao.equals(Set.of("confirmado_em", "confirmado_por"));
    }

    @Test
    void runtimeDoPilotoNaoRecebeDdlNemTabelasDeFluxosDesabilitados() {
        var matriz = MatrizGrantsRuntimeTenant.grants(false, true, false);
        assertTrue(matriz.values().stream().flatMap(Set::stream)
                .noneMatch(privilegio -> Set.of("CREATE", "ALTER", "DROP", "TRIGGER", "GRANT OPTION").contains(privilegio)));
        assertTrue(matriz.getOrDefault("flyway_schema_history", Set.of()).stream().allMatch("SELECT"::equals));
        assertTrue(!matriz.containsKey("convite_provisionamento_envio") && !matriz.containsKey("usuario_recuperacao_credencial"));
        assertTrue(Set.of("SELECT", "INSERT").equals(matriz.get("tenant_recibo_revogacao_sessao")));
    }
}
