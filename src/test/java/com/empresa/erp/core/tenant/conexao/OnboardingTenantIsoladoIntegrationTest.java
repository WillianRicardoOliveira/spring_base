package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class OnboardingTenantIsoladoIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String CONVITE = "/plataforma/organizacao/convite";
    private static final Duration PRAZO = Duration.ofSeconds(10);

    @org.junit.jupiter.api.BeforeAll
    static void exigirIsolamento() {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_REGISTRAR_LOCALIZACOES", matches = "true")
    void registraAsDuasLocalizacoesCandidatas() throws Exception {
        assertTrue(id("TENANT_A") != id("TENANT_B"), "Os tenants devem ser distintos.");
        String bancoA = configuracao("BANCO_A");
        String bancoB = configuracao("BANCO_B");
        assertTrue(!bancoA.equals(bancoB) && OnboardingMySqlIsoladoFixture.schemaAutorizado(bancoA, "erpdptonboard[a-z0-9_]{1,48}")
                && OnboardingMySqlIsoladoFixture.schemaAutorizado(bancoB, "erpdptonboard[a-z0-9_]{1,48}"), "Use schemas descartáveis distintos.");
        for (String sufixo : java.util.List.of("A", "B")) {
            var dados = Map.of("servidorId", id("SERVIDOR_" + sufixo), "banco", configuracao("BANCO_" + sufixo),
                    "referenciaCredencial", configuracao("REFERENCIA_" + sufixo),
                    "versaoSchema", configuracao("VERSAO_SCHEMA_" + sufixo));
            String rota = "/plataforma/tenant/" + id("TENANT_" + sufixo) + "/localizacoes-candidatas";
            var resposta = requisicao(origem("PLATAFORMA"), rota, configuracao("TOKEN_ADMISSAO"), dados);
            assertTrue(resposta.statusCode() == 200 || resposta.statusCode() == 201, "Candidata rejeitada.");
            long id = JSON.readTree(resposta.body()).path("localizacaoId").asLong();
            assertTrue(id > 0, "Registro não retornou a localização.");
            var repetida = requisicao(origem("PLATAFORMA"), rota, configuracao("TOKEN_ADMISSAO"), dados);
            assertEquals(200, repetida.statusCode());
            assertEquals(id, JSON.readTree(repetida.body()).path("localizacaoId").asLong());
            // Somente IDs de catálogo, sem dados de credencial.
            System.out.println("Localização da fixture " + sufixo + " = " + id);
        }
    }

    @Test
    void repeteAdmissaoComMesmaChaveERejeitaDadosDivergentes() throws Exception {
        URI plataforma = origem("PLATAFORMA");
        String caminho = operacoes("ADMISSAO");
        String token = configuracao("TOKEN_ADMISSAO");
        Map<String, Object> convite = Map.of("nomeOrganizacao", "Marcador A",
                "emailAdministrador", configuracao("EMAIL_ADMISSAO"));
        long localizacao = id("LOCALIZACAO_ADMISSAO");
        String chave = UUID.randomUUID().toString();
        var dados = Map.of("localizacaoId", localizacao, "chaveIdempotencia", chave, "convite", convite);
        JsonNode criada = comando(plataforma, caminho, token, dados, 201, "CRIADA");
        JsonNode repetida = comando(plataforma, caminho, token, dados, 200, "REPETIDA");
        long operacao = criada.path("operacaoId").asLong();
        assertTrue(operacao > 0);
        assertEquals(operacao, repetida.path("operacaoId").asLong());

        comando(plataforma, caminho, token, Map.of("localizacaoId", localizacao, "chaveIdempotencia", chave,
                "convite", Map.of("nomeOrganizacao", "Marcador divergente",
                        "emailAdministrador", configuracao("EMAIL_ADMISSAO"))), 409, "CHAVE_EM_CONFLITO");
    }

    @Test
    void rejeitaGeracaoObsoletaAntesDeRetomarComProvaConfirmada() throws Exception {
        URI plataforma = origem("PLATAFORMA");
        String caminho = operacoes("RECONCILIACAO") + "/" + id("OPERACAO_RECONCILIACAO") + "/reconciliacao";
        String token = configuracao("TOKEN_RECONCILIACAO");
        long geracao = id("GERACAO_RECONCILIACAO");
        comando(plataforma, caminho, token, Map.of("geracaoEsperada", geracao - 1,
                "prazoObservacaoMillis", 5000, "novoPrazoMillis", 60000), 409, "OPERACAO_INDISPONIVEL");
        comando(plataforma, caminho, token, Map.of("geracaoEsperada", geracao,
                "prazoObservacaoMillis", 5000, "novoPrazoMillis", 60000), 200, "RETOMADA");
    }

    @Test
    void consultaSemConsumirERepeticaoConfirmaOMesmoAceite() throws Exception {
        URI plataforma = origem("PLATAFORMA");
        var consulta = dadosConvite("ACEITE");
        String caminhoConsulta = CONVITE + "/consulta?fluxo=onboarding";
        String caminhoAceite = CONVITE + "/aceite/novo-usuario?fluxo=onboarding";
        var aceite = Map.of("operacao", consulta.get("operacao"), "subdominio", consulta.get("subdominio"),
                "token", consulta.get("token"), "senha", configuracao("SENHA_ACEITE"));

        requisitar(plataforma, caminhoConsulta, null, consulta, 204);
        requisitar(plataforma, caminhoConsulta, null, consulta, 204);
        requisitar(plataforma, caminhoAceite, null, aceite, 204);
        requisitar(plataforma, caminhoConsulta, null, consulta, 404);
        requisitar(plataforma, caminhoAceite, null, aceite, 204);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_ATIVACAO_SIMPLES", matches = "true")
    void rejeitaAtivacaoPrematuraEConfirmaAtivacaoDaOperacaoConcluida() throws Exception {
        URI plataforma = origem("PLATAFORMA");
        String token = configuracao("TOKEN_ATIVACAO");
        String prematura = operacoes("PREMATURA") + "/" + id("OPERACAO_PREMATURA") + "/ativacao";
        String concluida = operacoes("CONCLUIDA") + "/" + id("OPERACAO_CONCLUIDA") + "/ativacao";
        comando(plataforma, prematura, token, null, 409, "INELEGIVEL");
        comando(plataforma, concluida, token, null, 200, "ATIVADA");
        comando(plataforma, concluida, token, null, 200, "JA_ATIVADA");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_CHECKPOINT_PREPARADO", matches = "true")
    void recuperaAceitePersistidoSemReenviarToken() throws Exception {
        URI plataforma = origem("PLATAFORMA");
        String caminho = operacoes("RECUPERACAO") + "/" + id("OPERACAO_RECUPERACAO") + "/recuperacao-aceite";
        String token = configuracao("TOKEN_RECONCILIACAO");
        long geracao = id("GERACAO_RECUPERACAO");
        String subdominio = configuracao("SUBDOMINIO_RECUPERACAO");
        var dados = Map.of("geracaoEsperada", geracao, "subdominio", subdominio);
        requisitar(plataforma, caminho, configuracao("TOKEN_ADMISSAO"), dados, 403);
        comando(plataforma, caminho, token, Map.of("geracaoEsperada", geracao - 1,
                "subdominio", subdominio), 409, "ACEITE_NAO_CONFIRMADO");
        comando(plataforma, caminho, token, dados, 200, "ACEITE_CONFIRMADO");
        comando(plataforma, caminho, token, dados, 200, "ACEITE_CONFIRMADO");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_PROVA_ANTERIOR", matches = "true")
    void rejeitaProvaDeUmDespachoAnteriorApesarDaGeracaoAtualDoComando() throws Exception {
        String caminho = operacoes("PROVA_ANTERIOR") + "/" + id("OPERACAO_PROVA_ANTERIOR") + "/reconciliacao";
        comando(origem("PLATAFORMA"), caminho, configuracao("TOKEN_RECONCILIACAO"),
                Map.of("geracaoEsperada", id("GERACAO_PROVA_ANTERIOR"),
                        "prazoObservacaoMillis", 5000, "novoPrazoMillis", 60000),
                409, "EVIDENCIA_INSUFICIENTE");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_ATIVACAO_COMPLETA", matches = "true")
    void encerraOnboardingEPermiteLoginEmpresarialAposAtivacao() throws Exception {
        URI plataforma = origem("PLATAFORMA");
        URI empresa = origem("CONCLUIDA");
        String operacaoAtivacao = operacoes("CONCLUIDA") + "/" + id("OPERACAO_CONCLUIDA") + "/ativacao";
        var convite = dadosConvite("CONCLUIDA");
        var login = Map.of("email", configuracao("EMAIL_CONCLUIDA"), "senha", configuracao("SENHA_CONCLUIDA"));
        // O host anteriormente inelegível deve rejeitar a rota antes de autenticar.
        requisitar(empresa, "/login", null, login, 400);
        comando(plataforma, operacaoAtivacao, configuracao("TOKEN_ATIVACAO"), null, 200, "ATIVADA");
        requisitar(empresa, "/login", null, login, 200);
        requisitar(plataforma, CONVITE + "/consulta?fluxo=onboarding", null, convite, 404);
        requisitar(plataforma, CONVITE + "/aceite/novo-usuario?fluxo=onboarding", null,
                Map.of("operacao", convite.get("operacao"), "subdominio", convite.get("subdominio"),
                        "token", convite.get("token"), "senha", configuracao("SENHA_CONCLUIDA")), 404);
    }


    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_PREPARAR_EMPRESARIAIS", matches = "true")
    void admiteOsDoisTenantsDescartaveisPeloComandoAutorizado() throws Exception {
        conferirLocalizacoesCandidatas();
        assertTrue(id("TENANT_A") != id("TENANT_B"), "A fixture exige dois tenants.");
        for (String sufixo : java.util.List.of("A", "B")) {
            URI plataforma = origem("PLATAFORMA");
            var dados = Map.of("localizacaoId", id("LOCALIZACAO_" + sufixo),
                    "chaveIdempotencia", UUID.fromString(configuracao("CHAVE_" + sufixo)).toString(),
                    "convite", Map.of("nomeOrganizacao", "Marcador " + sufixo,
                            "emailAdministrador", "administrador-" + sufixo.toLowerCase(java.util.Locale.ROOT)
                                    + "@onboarding.invalid"));
            var resposta = requisicao(plataforma, operacoes(sufixo), configuracao("TOKEN_ADMISSAO"), dados);
            int status = resposta.statusCode();
            assertTrue(status == 201 || status == 200, "A admissão foi rejeitada.");
            var corpo = JSON.readTree(resposta.body());
            assertTrue((status == 201 ? "CRIADA" : "REPETIDA").equals(corpo.path("resultado").asText())
                    && corpo.path("operacaoId").asLong() > 0, "A admissão não identificou a operação.");
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_COLETOR_ISOLADO", matches = "true")
    void coletorContemUmConviteParaDestinatarioSintetico() throws Exception {
        URI coletor = origem("COLETOR");
        assertTrue("dpt-smtp.test".equals(coletor.getHost()), "O coletor deve ser o do ambiente isolado.");
        String email = configuracao("EMAIL_COLETOR");
        assertTrue(email.matches("[a-z0-9-]+@onboarding[.]invalid"), "Destinatário sintético inválido.");
        String filtro = java.net.URLEncoder.encode("to:" + email, java.nio.charset.StandardCharsets.UTF_8);
        long operacao = id("OPERACAO_RECIBO");
        var mensagens = lerColetor(coletor, "/api/v1/search?query=" + filtro);
        assertEquals(1, mensagens.path("total").asInt(-1));
        var lista = mensagens.path("messages");
        assertTrue(lista.isArray() && lista.size() == 1, "Resultado inesperado da busca.");
        String mensagem = lista.get(0).path("ID").asText();
        assertTrue(mensagem.matches("[a-zA-Z0-9_-]{1,100}"), "Identificador inválido no coletor.");
        var headers = lerColetor(coletor, "/api/v1/message/" + mensagem + "/headers");
        var correlacoes = headers.path("X-Erp-Onboarding-Delivery");
        assertTrue(correlacoes.isArray() && correlacoes.size() == 1
                && chaveEnvioAuditada(operacao).toString().equals(correlacoes.get(0).asText()),
                "Mensagem sem correlação com a intenção de envio.");
        confirmarRecibo(operacao, email);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_RECIBO_PREPARADO", matches = "true")
    void confirmaRegistroUnicoEReciboPersistido() throws Exception {
        confirmarRecibo(id("OPERACAO_RECIBO"), configuracao("EMAIL_RECIBO"));
    }

    private static void confirmarRecibo(long operacao, String email) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_RECIBO",
                "erpdptonboard[a-z0-9_]{1,48}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT COUNT(*), COUNT(aceito_em), COUNT(provisionamento_credencial_em)
                        FROM convite_organizacao
                        WHERE provisionamento_operacao_id = ?
                          AND CAST(email_administrador AS BINARY) = CAST(? AS BINARY)
                        """)) {
            consulta.setLong(1, operacao);
            consulta.setString(2, email);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next());
                assertEquals(1, linha.getLong(1));
                assertEquals(1, linha.getLong(2));
                assertEquals(1, linha.getLong(3));
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha na leitura da evidência do convite isolado.");
        }
    }


    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_ATIVAR_AB", matches = "true")
    void ativaAsDuasFixturesPeloComandoAuditado() throws Exception {
        assertTrue(id("TENANT_A") != id("TENANT_B"), "A fixture exige dois tenants.");
        assertTrue(id("OPERACAO_A") != id("OPERACAO_B"), "A fixture exige operações distintas.");
        conferirCheckpointsAntesDaAtivacao("A");
        conferirCheckpointsAntesDaAtivacao("B");
        for (String sufixo : java.util.List.of("A", "B")) {
            conferirControleInicial(sufixo, false);
            String caminho = operacoes(sufixo) + "/" + id("OPERACAO_" + sufixo) + "/ativacao";
            var resposta = requisicao(origem("PLATAFORMA"), caminho, configuracao("TOKEN_ATIVACAO"), null);
            assertEquals(200, resposta.statusCode());
            String resultado = JSON.readTree(resposta.body()).path("resultado").asText();
            assertEquals("ATIVADA", resultado, "A fixture deve iniciar antes da ativação.");
            conferirControleInicial(sufixo, true);
            var evento = ativacaoConfirmada(sufixo);
            var repetida = requisicao(origem("PLATAFORMA"), caminho, configuracao("TOKEN_ATIVACAO"), null);
            assertEquals(200, repetida.statusCode());
            assertEquals("JA_ATIVADA", JSON.readTree(repetida.body()).path("resultado").asText());
            assertEquals(evento, ativacaoConfirmada(sufixo));
            if ("A".equals(sufixo)) {
                conferirControleInicial("B", false);
            }
        }
    }

    private static java.time.LocalDateTime ativacaoConfirmada(String sufixo) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT a.ativado_em FROM tenant_ativacao a JOIN tenant t ON t.id = a.tenant_id
                        WHERE a.tenant_id = ? AND a.operacao_id = ? AND a.localizacao_id = ?
                          AND a.autorizado_por = ? AND a.geracao_provisionamento > 0
                          AND t.estado_ciclo_vida = 'ATIVO' AND t.acesso_habilitado = TRUE
                          AND t.localizacao_banco_tenant_id = a.localizacao_id
                        """)) {
            consulta.setQueryTimeout(5);
            consulta.setLong(1, id("TENANT_" + sufixo));
            consulta.setLong(2, id("OPERACAO_" + sufixo));
            consulta.setLong(3, id("LOCALIZACAO_" + sufixo));
            consulta.setLong(4, id("ATOR_ATIVACAO"));
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next(), "Ativação auditada ausente.");
                var data = linha.getObject(1, java.time.LocalDateTime.class);
                assertTrue(!linha.next(), "A ativação deve produzir um único registro.");
                return data;
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha na leitura independente da ativação.");
        }
    }

    private static void conferirControleInicial(String sufixo, boolean ativada) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_RECIBO_" + sufixo,
                "erpdptonboard[a-z0-9_]{1,48}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT geracao, emissao_bloqueada, revisao_suspensao FROM tenant_seguranca_sessao
                        WHERE id = 1 AND tenant_id = ?
                        """)) {
            consulta.setLong(1, id("TENANT_" + sufixo));
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next(), "Controle empresarial da fixture ausente.");
                long geracao = linha.getLong(1);
                boolean bloqueada = linha.getBoolean(2);
                assertTrue(linha.getObject(3) == null && !linha.next(), "Use uma fixture de ativação inicial.");
                assertTrue((!ativada && geracao == 0 && bloqueada) || (geracao == 1 && !bloqueada),
                        "A geração inicial diverge da etapa.");
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao verificar a geração da fixture.");
        }
    }

    private static void conferirCheckpointsAntesDaAtivacao(String sufixo) throws Exception {
        long operacao = id("OPERACAO_" + sufixo);
        try (var central = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = central.prepareStatement("""
                        SELECT COUNT(*) FROM tenant_provisionamento_operacao o
                        JOIN localizacao_banco_tenant l ON l.id = o.localizacao_id AND l.tenant_id = o.tenant_id
                        WHERE o.id = ? AND o.tenant_id = ? AND o.localizacao_id = ?
                          AND CAST(l.nome_banco AS BINARY) = CAST(? AS BINARY)
                          AND o.estado = 'CONCLUIDA' AND o.etapa = 'VALIDAR_FINAL'
                          AND EXISTS (SELECT 1 FROM tenant_provisionamento_evento e WHERE e.operacao_id = o.id
                              AND e.etapa_anterior = 'CRIAR_BANCO' AND e.tipo_evento = 'ETAPA_AVANCADA')
                          AND EXISTS (SELECT 1 FROM tenant_provisionamento_evento e WHERE e.operacao_id = o.id
                              AND e.etapa_anterior = 'REGISTRAR_CONVITE' AND e.tipo_evento = 'ETAPA_AVANCADA')
                          AND EXISTS (SELECT 1 FROM tenant_provisionamento_evento e WHERE e.operacao_id = o.id
                              AND e.tipo_evento = 'ACEITE_CONFIRMADO')
                          AND EXISTS (SELECT 1 FROM tenant_provisionamento_evento e WHERE e.operacao_id = o.id
                              AND e.etapa_anterior = 'PROVISIONAR_ADMIN' AND e.tipo_evento = 'ETAPA_AVANCADA')
                          AND EXISTS (SELECT 1 FROM tenant_provisionamento_evento e WHERE e.operacao_id = o.id
                              AND e.etapa_anterior = 'VALIDAR_FINAL' AND e.tipo_evento = 'CONCLUIDA')
                        """)) {
            consulta.setLong(1, operacao);
            consulta.setLong(2, id("TENANT_" + sufixo));
            consulta.setLong(3, id("LOCALIZACAO_" + sufixo));
            consulta.setString(4, configuracao("RECIBO_" + sufixo + "_SCHEMA"));
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next());
                assertEquals(1, linha.getLong(1), "Checkpoints centrais incompletos.");
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao consultar os checkpoints centrais.");
        }
        try (var empresa = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_RECIBO_" + sufixo,
                "erpdptonboard[a-z0-9_]{1,48}", true);
                var consulta = empresa.prepareStatement("""
                        SELECT COUNT(*) FROM convite_organizacao convite
                        JOIN convite_provisionamento_admin admin
                          ON admin.convite_id = convite.id AND admin.operacao_id = convite.provisionamento_operacao_id
                        WHERE admin.operacao_id = ? AND convite.aceito_em IS NOT NULL
                          AND convite.provisionamento_credencial_em IS NOT NULL
                        """)) {
            consulta.setLong(1, operacao);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next());
                assertEquals(1, linha.getLong(1), "Recibo empresarial ausente ou duplicado.");
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao consultar o recibo empresarial.");
        }
    }


    private static void conferirLocalizacoesCandidatas() throws Exception {
        assertTrue(id("LOCALIZACAO_A") != id("LOCALIZACAO_B"), "Use duas localizações distintas.");
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT localizacao.nome_banco
                        FROM localizacao_banco_tenant localizacao
                        JOIN tenant ON tenant.id = localizacao.tenant_id
                        JOIN servidor_banco servidor ON servidor.id = localizacao.servidor_banco_id
                        WHERE localizacao.id = ? AND tenant.id = ?
                          AND tenant.estado_ciclo_vida = 'EM_PROVISIONAMENTO' AND tenant.acesso_habilitado = FALSE
                          AND localizacao.estado_localizacao = 'PREPARANDO' AND servidor.estado_servidor = 'ATIVO'
                        """)) {
            var schemas = new java.util.HashSet<String>();
            for (String sufixo : java.util.List.of("A", "B")) {
                consulta.setLong(1, id("LOCALIZACAO_" + sufixo));
                consulta.setLong(2, id("TENANT_" + sufixo));
                try (var linha = consulta.executeQuery()) {
                    assertTrue(linha.next(), "Localização candidata ausente ou inelegível.");
                    String schema = linha.getString(1);
                    assertTrue(schema != null && OnboardingMySqlIsoladoFixture.schemaAutorizado(schema, "erpdptonboard[a-z0-9_]{1,48}")
                            && schemas.add(schema) && !linha.next(), "Schema descartável inválido ou compartilhado.");
                }
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao verificar as localizações candidatas.");
        }
    }


    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_ADMIN_CONCORRENTE", matches = "true")
    void atribuicaoESuspensaoConcorrentesGeramUmaAuditoriaPorTransicao() throws Exception {
        long perfil = id("PERFIL_AUTORIDADE");
        long tenant = id("TENANT_SUSPENSAO");
        URI plataforma = origem("PLATAFORMA");
        String atribuicao = "/plataforma/perfil/" + perfil + "/autoridades-tenant/PROVISIONAR";
        String suspensao = "/plataforma/tenant/" + tenant + "/suspensao";
        String semAutoridade = configuracao("TOKEN_RECONCILIACAO");
        requisitar(plataforma, atribuicao, semAutoridade, null, 403);
        requisitar(plataforma, suspensao, semAutoridade, null, 403);
        verificarComandosConcorrentes(plataforma, atribuicao, configuracao("TOKEN_ATRIBUICAO"),
                "ATRIBUIDA", "JA_ATRIBUIDA");
        verificarComandosConcorrentes(plataforma, suspensao, configuracao("TOKEN_SUSPENSAO"),
                "SUSPENSO", "JA_SUSPENSO");

        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT (SELECT COUNT(*) FROM tenant_atribuicao_autoridade WHERE perfil_id = ?),
                               (SELECT COUNT(*) FROM tenant_suspensao evento
                                  JOIN tenant ON tenant.id = evento.tenant_id
                                    AND tenant.revisao_catalogo = evento.revisao_catalogo
                                WHERE tenant.id = ? AND tenant.estado_ciclo_vida = 'SUSPENSO'
                                  AND tenant.acesso_habilitado = FALSE)
                        """)) {
            consulta.setLong(1, perfil);
            consulta.setLong(2, tenant);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next());
                assertEquals(1, linha.getLong(1));
                assertEquals(1, linha.getLong(2));
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Não foi possível conferir a auditoria isolada.");
        }
    }

    private static void verificarComandosConcorrentes(URI origem, String rota, String token,
            String primeiraTransicao, String repeticao) throws Exception {
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        var inicio = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<String> chamada = () -> {
            assertTrue(inicio.await(5, java.util.concurrent.TimeUnit.SECONDS));
            var resposta = requisicao(origem, rota, token, null);
            assertEquals(200, resposta.statusCode());
            return JSON.readTree(resposta.body()).path("resultado").asText();
        };
        try {
            var primeira = executor.submit(chamada);
            var segunda = executor.submit(chamada);
            inicio.countDown();
            var a = primeira.get(15, java.util.concurrent.TimeUnit.SECONDS);
            var b = segunda.get(15, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue((primeiraTransicao.equals(a) && repeticao.equals(b))
                    || (repeticao.equals(a) && primeiraTransicao.equals(b)), "Transições concorrentes inesperadas.");
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    private static UUID chaveEnvioAuditada(long operacao) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT chave_evento FROM tenant_provisionamento_evento
                        WHERE operacao_id = ? AND tipo_evento = 'EFEITO_SOLICITADO'
                          AND etapa_posterior = 'ENVIAR_CONVITE'
                        """)) {
            consulta.setLong(1, operacao);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next(), "Intenção de envio ausente.");
                byte[] chave = linhas.getBytes(1);
                assertTrue(chave != null && chave.length == 16 && !linhas.next(),
                        "A intenção de envio deve ser única.");
                var buffer = java.nio.ByteBuffer.wrap(chave);
                return new UUID(buffer.getLong(), buffer.getLong());
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao consultar a intenção isolada.");
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_ACEITAR_AB", matches = "true")
    void aceitaOsDoisConvitesCorrelacionadosDoColetorIsolado() throws Exception {
        URI plataforma = origem("PLATAFORMA");
        URI coletor = origem("COLETOR");
        assertTrue("dpt-smtp.test".equals(coletor.getHost()), "Coletor isolado inválido.");
        assertTrue(id("OPERACAO_A") != id("OPERACAO_B"));
        for (String sufixo : java.util.List.of("A", "B")) {
            long operacao = id("OPERACAO_" + sufixo);
            String subdominio = configuracao("SUBDOMINIO_" + sufixo);
            assertTrue(subdominio.matches("[a-z0-9-]{1,63}"), "Subdomínio da fixture inválido.");
            String email = "administrador-" + sufixo.toLowerCase(java.util.Locale.ROOT) + "@onboarding.invalid";
            String filtro = java.net.URLEncoder.encode("to:" + email, java.nio.charset.StandardCharsets.UTF_8);
            var caixa = lerColetor(coletor, "/api/v1/search?query=" + filtro);
            var lista = caixa.path("messages");
            assertTrue(caixa.path("total").asInt(-1) == 1 && lista.isArray() && lista.size() == 1,
                    "O coletor deve conter um único convite por destinatário da fixture.");
            String mensagem = lista.get(0).path("ID").asText();
            assertTrue(mensagem.matches("[a-zA-Z0-9_-]{1,100}"), "Identificador inválido no coletor.");
            String caminho = "/api/v1/message/" + mensagem;
            var chaves = lerColetor(coletor, caminho + "/headers").path("X-Erp-Onboarding-Delivery");
            assertTrue(chaves.isArray() && chaves.size() == 1
                    && chaveEnvioAuditada(operacao).toString().equals(chaves.get(0).asText()),
                    "O convite não corresponde ao despacho auditado.");
            String token = tokenDaMensagem(lerColetor(coletor, caminho), plataforma, operacao, subdominio);
            var dados = Map.of("operacao", operacao, "subdominio", subdominio, "token", token);
            requisitar(plataforma, CONVITE + "/consulta?fluxo=onboarding", null, dados, 204);
            var aceite = new java.util.HashMap<String, Object>(dados);
            aceite.put("senha", configuracao("SENHA_ACEITE_" + sufixo));
            requisitar(plataforma, CONVITE + "/aceite/novo-usuario?fluxo=onboarding", null, aceite, 204);
        }
    }

    private static String tokenDaMensagem(JsonNode mensagem, URI plataforma, long operacao, String subdominio) {
        String destino = plataforma.resolve("/convites/organizacao/onboarding").toASCIIString()
                + "#fluxo=onboarding&operacao=" + operacao + "&subdominio=" + subdominio + "&token=";
        var correspondencia = java.util.regex.Pattern.compile(
                java.util.regex.Pattern.quote(destino) + "([A-Za-z0-9_-]{43})(?![A-Za-z0-9_&=-])")
                .matcher(mensagem.path("Text").asText());
        assertTrue(correspondencia.find(), "O convite não corresponde ao host e à operação esperados.");
        String token = correspondencia.group(1);
        assertTrue(!correspondencia.find(), "Mensagem com mais de um link de aceite correspondente.");
        return token;
    }


    private static JsonNode lerColetor(URI coletor, String caminho) throws Exception {
        String credencial = configuracao("USUARIO_COLETOR") + ":" + configuracao("SENHA_COLETOR");
        String basica = java.util.Base64.getEncoder().encodeToString(
                credencial.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var pedido = HttpRequest.newBuilder(coletor.resolve(caminho))
                .header("Authorization", "Basic " + basica).timeout(PRAZO).GET().build();
        var resposta = enviar(pedido);
        assertEquals(200, resposta.statusCode());
        try {
            return JSON.readTree(resposta.body());
        } catch (RuntimeException falha) {
            throw new AssertionError("Resposta do coletor inválida.");
        }
    }


    @Test
    @org.junit.jupiter.api.Timeout(210)
    @EnabledIfEnvironmentVariable(named = "DPT_IT_CICLO_DUAS_INSTANCIAS", matches = "true")
    void suspendeDrenaEReativaNasDuasInstanciasReais() throws Exception {
        URI plataforma = origem("PLATAFORMA");
        URI a = origem("CICLO_INSTANCIA_A");
        URI b = origem("CICLO_INSTANCIA_B");
        assertTrue(a.getHost().equals(b.getHost()) && a.getPort() != b.getPort(),
                "Use dois ingressos do mesmo tenant, para processos distintos.");
        long tenant = id("CICLO_TENANT");
        var login = Map.of("email", configuracao("CICLO_EMAIL"), "senha", configuracao("CICLO_SENHA"));
        String antigo = JSON.readTree(requisitar(a, "/login", null, login, 200)).path("refreshToken").asText();
        assertTrue(!antigo.isBlank(), "A sessão inicial não foi criada.");
        requisitar(b, "/login", null, login, 200);
        assertTrue(conexoesDoRuntime() >= 2, "As duas instâncias devem manter conexões no schema da fixture.");

        String rota = "/plataforma/tenant/" + tenant;
        comando(plataforma, rota + "/suspensao", configuracao("TOKEN_SUSPENSAO"), null, 200, "SUSPENSO");
        requisitar(a, "/login", null, login, 400);
        requisitar(b, "/login", null, login, 400);

        verificarIndisponibilidadeDedicada(plataforma, tenant, rota, a, b, login);
        long limite = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(35);
        long revisao = 0;
        long abertas;
        do {
            revisao = revisaoRevogada(tenant);
            abertas = conexoesDoRuntime();
            if (revisao > 0 && abertas == 0) {
                break;
            }
            Thread.sleep(100);
        } while (System.nanoTime() < limite);
        assertTrue(revisao > 0 && abertas == 0, "Revogação ou drenagem não confirmada.");

        comando(plataforma, rota + "/suspensoes/" + revisao + "/reativacao",
                configuracao("CICLO_TOKEN_REATIVACAO"), null, 200, "REATIVADO");
        for (URI instancia : java.util.List.of(a, b)) {
            var rejeitado = requisicao(instancia, "/login/refresh", null, Map.of("refreshToken", antigo));
            assertTrue(rejeitado.statusCode() >= 400 && rejeitado.statusCode() < 500,
                    "Refresh de uma geração antiga deveria ser rejeitado.");
            requisitar(instancia, "/login", null, login, 200);
        }
    }

    private static void verificarIndisponibilidadeDedicada(URI plataforma, long tenant, String rota,
            URI a, URI b, Map<String, String> login) throws Exception {
        if (!"true".equals(System.getenv("DPT_IT_CICLO_CREDENCIAL_INDISPONIVEL"))) {
            return;
        }
        String referencia = "dpt-revogacao:" + tenant + ":" + id("CICLO_LOCALIZACAO");
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(referencia.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String nome = java.util.HexFormat.of().formatHex(digest) + ".autorizacao.dpapi";
        var arquivo = java.nio.file.Path.of(configuracao("CICLO_DIRETORIO_REVOGACAO")).resolve(nome);
        assertTrue(java.nio.file.Files.notExists(arquivo), "A autorizacao da fixture deve comecar ausente.");
        long revisao = revisaoSuspensa(tenant, false);
        assertTrue(revisao > 0, "A suspensao deve deixar uma pendencia central.");
        assertEquals(409, requisicao(plataforma, rota + "/suspensoes/" + revisao + "/reativacao",
                configuracao("CICLO_TOKEN_REATIVACAO"), null).statusCode());
        requisitar(a, "/login", null, login, 400);
        requisitar(b, "/login", null, login, 400);
        assertTrue(java.nio.file.Files.notExists(arquivo), "Publique a autorizacao apenas depois da fase de bloqueio.");
        System.out.println("Fixture isolada: bloqueio confirmado. O operador pode publicar a autorizacao da revogacao.");
        long limite = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(90);
        do {
            if (java.nio.file.Files.isRegularFile(arquivo, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
            Thread.sleep(250);
        } while (System.nanoTime() < limite);
        throw new AssertionError("A autorizacao da fixture nao foi publicada no prazo.");
    }

    private static long conexoesDoRuntime() throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_CICLO_CONTAGEM",
                "erpdptonboard[a-z0-9_]{1,48}", true);
                var consulta = conexao.createStatement();
                var linhas = consulta.executeQuery("""
                        SELECT COUNT(*) FROM information_schema.PROCESSLIST
                        WHERE USER = SUBSTRING_INDEX(CURRENT_USER(), '@', 1)
                          AND ID <> CONNECTION_ID() AND DB = DATABASE()
                        """)) {
            assertTrue(linhas.next());
            return linhas.getLong(1);
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao observar conexões do runtime da fixture.");
        }
    }

    private static long revisaoRevogada(long tenant) throws Exception {
        return revisaoSuspensa(tenant, true);
    }

    private static long revisaoSuspensa(long tenant, boolean revogada) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT r.revisao_catalogo FROM tenant_revogacao_suspensao r
                        JOIN tenant t ON t.id = r.tenant_id AND t.revisao_catalogo = r.revisao_catalogo
                        WHERE t.id = ? AND t.estado_ciclo_vida = 'SUSPENSO'
                          AND ((? AND r.confirmado_em IS NOT NULL AND r.geracao_empresarial > 0)
                               OR (NOT ? AND r.confirmado_em IS NULL))
                        """)) {
            consulta.setLong(1, tenant);
            consulta.setBoolean(2, revogada);
            consulta.setBoolean(3, revogada);
            try (var linhas = consulta.executeQuery()) {
                return linhas.next() ? linhas.getLong(1) : 0;
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao observar checkpoint da fixture.");
        }
    }


    private static Map<String, Object> dadosConvite(String fixture) {
        return Map.of("operacao", id("OPERACAO_" + fixture),
                "subdominio", configuracao("SUBDOMINIO_" + fixture),
                "token", configuracao("TOKEN_" + fixture));
    }

    private static String operacoes(String fixture) {
        return "/plataforma/tenant/" + id("TENANT_" + fixture) + "/provisionamentos";
    }

    private static JsonNode comando(URI origem, String caminho, String token, Map<String, ?> dados,
            int status, String resultado) throws Exception {
        JsonNode resposta = JSON.readTree(requisitar(origem, caminho, token, dados, status));
        assertTrue(resultado.equals(resposta.path("resultado").asText()), "Resultado inesperado do comando.");
        return resposta;
    }

    private static String requisitar(URI origem, String caminho, String token, Map<String, ?> dados, int status)
            throws Exception {
        var resposta = requisicao(origem, caminho, token, dados);
        assertEquals(status, resposta.statusCode());
        return resposta.body();
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_LOGIN_ISOLADO", matches = "true")
    void loginIsolaContasComMesmoEmailERefreshEntreTresOrigens() throws Exception {
        var origens = java.util.List.of(origem("PLATAFORMA"), origem("LOGIN_A"), origem("LOGIN_B"));
        assertEquals(3, origens.stream().map(URI::getHost).distinct().count());
        var senhas = java.util.List.of(configuracao("LOGIN_SENHA_PLATAFORMA"),
                configuracao("LOGIN_SENHA_A"), configuracao("LOGIN_SENHA_B"));
        assertEquals(3, new java.util.HashSet<>(senhas).size());
        String email = configuracao("LOGIN_EMAIL_COMPARTILHADO");
        for (int i = 0; i < origens.size(); i++) {
            URI origemAtual = origens.get(i);
            int outra = (i + 1) % origens.size();
            requisitar(origemAtual, "/login", null, Map.of("email", email, "senha", senhas.get(outra)), 401);
            var login = JSON.readTree(requisitar(origemAtual, "/login", null,
                    Map.of("email", email, "senha", senhas.get(i)), 200));
            String refresh = login.path("refreshToken").asText();
            assertTrue(!refresh.isBlank());
            var renovacao = Map.of("refreshToken", refresh);
            for (URI origemAlheia : origens) {
                if (!origemAtual.equals(origemAlheia)) {
                    var erro = JSON.readTree(requisitar(origemAlheia, "/login/refresh", null, renovacao, 401));
                    assertEquals("REFRESH_TOKEN_INVALIDO", erro.path("erro").asText());
                }
            }
            requisitar(origemAtual, "/login/refresh", null, renovacao, 200);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_AUTORIZACAO_AB", matches = "true")
    void vinculoOrganizacionalELimiteDeTenantSaoAplicadosNoIngresso() throws Exception {
        URI a = origem("LOGIN_A");
        URI b = origem("LOGIN_B");
        assertTrue(!a.getHost().equals(b.getHost()));
        for (String sufixo : java.util.List.of("A", "B")) {
            URI atual = "A".equals(sufixo) ? a : b;
            URI alheia = "A".equals(sufixo) ? b : a;
            var sessao = acessar(atual, sufixo);
            String bearer = sessao.path("token").asText();
            assertTrue(!bearer.isBlank());
            long autorizada = id("ORGANIZACAO_LOGIN_" + sufixo);
            long semVinculo = id("ORGANIZACAO_SEM_VINCULO_" + sufixo);
            assertTrue(autorizada != semVinculo);
            conferirOrganizacaoSemVinculo(sufixo, semVinculo);

            var disponiveis = leitura(atual, "/organizacao/disponiveis", bearer, null);
            assertEquals(200, disponiveis.statusCode());
            var organizacoes = JSON.readTree(disponiveis.body());
            assertTrue(organizacoes.isArray());
            boolean encontrouAutorizada = false;
            for (var organizacao : organizacoes) {
                long idOrganizacao = organizacao.path("id").asLong();
                assertTrue(idOrganizacao != semVinculo);
                encontrouAutorizada |= idOrganizacao == autorizada;
            }
            assertTrue(encontrouAutorizada);
            assertEquals(200, leitura(atual, "/usuario", bearer, autorizada).statusCode());
            var indevida = leitura(atual, "/usuario", bearer, semVinculo);
            assertEquals(403, indevida.statusCode());
            var erro = JSON.readTree(indevida.body());
            var status = erro.path("status");
            assertTrue(status.isIntegralNumber());
            assertEquals(indevida.statusCode(), status.intValue());
            assertEquals("ACESSO_NEGADO", erro.path("erro").stringValue());
            assertEquals(401, leitura(alheia, "/organizacao/disponiveis", bearer, null).statusCode());
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_REFRESH_CONCORRENTE", matches = "true")
    void refreshConcorrenteTemUmVencedorQuePermaneceValido() throws Exception {
        URI origem = origem("LOGIN_A");
        String refresh = acessar(origem, "A").path("refreshToken").asText();
        assertTrue(!refresh.isBlank());
        var dados = Map.of("refreshToken", refresh);
        var inicio = new java.util.concurrent.CountDownLatch(2);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<HttpResponse<String>> renovar = () -> {
                inicio.countDown();
                assertTrue(inicio.await(5, java.util.concurrent.TimeUnit.SECONDS));
                return requisicao(origem, "/login/refresh", null, dados);
            };
            var primeira = executor.submit(renovar);
            var segunda = executor.submit(renovar);
            var respostas = java.util.List.of(primeira.get(15, java.util.concurrent.TimeUnit.SECONDS),
                    segunda.get(15, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(java.util.List.of(200, 401), respostas.stream().map(HttpResponse::statusCode).sorted().toList());
            var vencedora = respostas.stream().filter(resposta -> resposta.statusCode() == 200).findFirst().orElseThrow();
            String novo = JSON.readTree(vencedora.body()).path("refreshToken").asText();
            assertTrue(!novo.isBlank() && !novo.equals(refresh));
            requisitar(origem, "/login/refresh", null, dados, 401);
            requisitar(origem, "/login/refresh", null, Map.of("refreshToken", novo), 200);
        } finally {
            executor.shutdownNow();
        }
    }

    private static void conferirOrganizacaoSemVinculo(String sufixo, long organizacao) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_RECIBO_" + sufixo,
                "erpdptonboard[a-z0-9_]{1,48}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT o.id FROM organizacao o JOIN usuario u ON u.email = ? AND u.status = 0
                        WHERE o.id = ? AND o.status = 0
                          AND NOT EXISTS (SELECT 1 FROM usuario_organizacao v
                              WHERE v.id_usuario = u.id AND v.id_organizacao = o.id AND v.status = 0)
                        """)) {
            consulta.setQueryTimeout(5);
            consulta.setString(1, configuracao("LOGIN_EMAIL_COMPARTILHADO"));
            consulta.setLong(2, organizacao);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next() && !linha.next(),
                        "A fixture exige organização ativa existente sem vínculo com a conta.");
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao conferir a organização da fixture.");
        }
    }

    private static JsonNode acessar(URI origem, String sufixo) throws Exception {
        return JSON.readTree(requisitar(origem, "/login", null, Map.of(
                "email", configuracao("LOGIN_EMAIL_COMPARTILHADO"), "senha", configuracao("LOGIN_SENHA_" + sufixo)), 200));
    }

    private static HttpResponse<String> leitura(URI origem, String caminho, String bearer, Long organizacao)
            throws Exception {
        String prefixoApi = origem.getPath().startsWith("/api") ? "/api" : "";
        var pedido = HttpRequest.newBuilder(origem.resolve(prefixoApi + caminho)).timeout(PRAZO)
                .header("Authorization", "Bearer " + bearer).GET();
        if (organizacao != null) {
            pedido.header("X-Organizacao-Id", organizacao.toString());
        }
        return enviar(pedido.build());
    }

    private static HttpResponse<String> requisicao(URI origem, String caminho, String token, Map<String, ?> dados)
            throws Exception {
        String prefixoApi = origem.getPath().startsWith("/api") ? "/api" : "";
        var pedido = HttpRequest.newBuilder(origem.resolve(prefixoApi + caminho)).timeout(PRAZO);
        if (token != null) {
            pedido.header("Authorization", "Bearer " + token);
        }
        if (dados == null) {
            pedido.POST(HttpRequest.BodyPublishers.noBody());
        } else {
            pedido.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(dados)));
        }
        return enviar(pedido.build());
    }

    private static HttpResponse<String> enviar(HttpRequest pedido) throws Exception {
        try {
            // Sem redirects ou proxy. A verificação de identidade HTTPS da JVM permanece ativa.
            var cliente = HttpClient.newBuilder().connectTimeout(PRAZO)
                    .proxy(new java.net.ProxySelector() {
                        @Override
                        public java.util.List<java.net.Proxy> select(URI uri) {
                            return java.util.List.of(java.net.Proxy.NO_PROXY);
                        }

                        @Override
                        public void connectFailed(URI uri, java.net.SocketAddress endereco, java.io.IOException erro) {
                            // A falha chega ao chamador pelo resultado da requisição.
                        }
                    }).build();
            return cliente.send(pedido, HttpResponse.BodyHandlers.ofString());
        } catch (java.io.IOException falha) {
            throw new AssertionError("Falha de transporte no ambiente isolado.");
        }
    }

    private static URI origem(String fixture) throws Exception {
        URI uri = URI.create(configuracao("ORIGEM_" + fixture));
        assertTrue(System.getProperty("jdk.net.hosts.file") != null
                && "https".equals(uri.getScheme()) && uri.getHost() != null && uri.getPort() > 0
                && uri.getRawUserInfo() == null && uri.getRawQuery() == null && uri.getRawFragment() == null
                && (uri.getPath().isEmpty() || uri.getPath().equals("/") || uri.getPath().equals("/api")), "Origem HTTPS isolada inválida.");
        assertTrue(Arrays.stream(InetAddress.getAllByName(uri.getHost())).allMatch(InetAddress::isLoopbackAddress),
                "A origem deve resolver exclusivamente para loopback.");
        return uri;
    }

    private static long id(String nome) {
        String valor = configuracao(nome);
        assertTrue(valor.matches("[1-9][0-9]{0,17}"), "Identificador sintético inválido.");
        return Long.parseLong(valor);
    }

    private static String configuracao(String nome) {
        String valor = System.getenv("DPT_IT_ONBOARDING_" + nome);
        assertTrue(valor != null && !valor.isBlank(), "Configuração ausente: DPT_IT_ONBOARDING_" + nome);
        return valor;
    }
}
