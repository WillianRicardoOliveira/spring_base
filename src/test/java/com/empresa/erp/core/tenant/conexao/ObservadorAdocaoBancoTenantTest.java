package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.time.Instant;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository.Modalidade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import org.junit.jupiter.api.Test;

class ObservadorAdocaoBancoTenantTest {
    private static final UUID INSTANCIA = UUID.fromString("9ad6808a-f33d-11f1-bc95-f854f684813e");
    private final ObservadorAdocaoBancoTenant observador = new ObservadorAdocaoBancoTenant();

    @Test
    void preAtivacaoExigeTenantLocalizacaoGeracaoERevisaoDaCandidata() {
        var revisao = java.time.LocalDateTime.of(2026, 12, 9, 12, 0);
        var candidata = new com.empresa.erp.domain.plataforma.tenant.repository
                .AtivacaoTenantPlataformaRepository.Candidata(1, 9, 2, 4, revisao, 0, 0, 0, "PREPARANDO");
        var destino = new MetadadosConexaoTenant(1L, 2L, 3L, "localhost", 63268,
                "erp_dpt_dev_a", "runtime-a", "20");
        var outraLocalizacao = new MetadadosConexaoTenant(1L, 3L, 3L, "localhost", 63268,
                "erp_dpt_dev_b", "runtime-b", "20");
        var outroTenant = new MetadadosConexaoTenant(2L, 2L, 3L, "localhost", 63268,
                "erp_dpt_dev_b", "runtime-b", "20");

        assertTrue(AdaptadorObservacaoProvisionamentoMySql.correspondeCandidata(candidata, destino, 4, revisao));
        assertFalse(AdaptadorObservacaoProvisionamentoMySql.correspondeCandidata(candidata, destino, 3, revisao));
        assertFalse(AdaptadorObservacaoProvisionamentoMySql.correspondeCandidata(
                candidata, destino, 4, revisao.plusNanos(1)));
        assertFalse(AdaptadorObservacaoProvisionamentoMySql.correspondeCandidata(
                candidata, outraLocalizacao, 4, revisao));
        assertFalse(AdaptadorObservacaoProvisionamentoMySql.correspondeCandidata(candidata, outroTenant, 4, revisao));
    }

    @Test
    void validacaoFinalDaAdocaoMantemIdentidadeDaEtapaSeparadaDaProvaOriginal() {
        var etapaFinal = new com.empresa.erp.domain.plataforma.tenant.provisionamento
                .EfeitosExternosProvisionamentoTenantPort.Identidade(9, 1, 2, Etapa.VALIDAR_FINAL);
        var prova = AdaptadorObservacaoProvisionamentoMySql.identidadeProvaOnboarding(etapaFinal, Modalidade.ADOCAO);
        assertEquals(Etapa.CRIAR_BANCO, prova.etapa());
        assertEquals(Etapa.VALIDAR_FINAL, etapaFinal.etapa());
        assertEquals(etapaFinal.localizacaoId(), prova.localizacaoId());
        assertEquals(etapaFinal, AdaptadorObservacaoProvisionamentoMySql.identidadeProvaOnboarding(
                etapaFinal, Modalidade.CRIACAO));
    }

    @Test
    void administradorDaAdocaoMantemIdentidadeAdministrativaPropria() {
        var administrador = new com.empresa.erp.domain.plataforma.tenant.provisionamento
                .EfeitosExternosProvisionamentoTenantPort.Identidade(9, 1, 2, Etapa.PROVISIONAR_ADMIN);
        var prova = AdaptadorObservacaoProvisionamentoMySql.identidadeProvaOnboarding(administrador, Modalidade.ADOCAO);
        assertEquals(Etapa.CRIAR_BANCO, prova.etapa());
        assertEquals(Etapa.PROVISIONAR_ADMIN, administrador.etapa());
        assertEquals(administrador.operacaoId(), prova.operacaoId());
        assertEquals(administrador.tenantId(), prova.tenantId());
        assertEquals(administrador.localizacaoId(), prova.localizacaoId());
        assertEquals(administrador, AdaptadorObservacaoProvisionamentoMySql.identidadeProvaOnboarding(
                administrador, Modalidade.CRIACAO));
    }

    @Test
    void resgateDistingueEtapaAtualIntencaoDeEnvioEProvaOriginal() {
        var envio = new com.empresa.erp.domain.plataforma.tenant.provisionamento
                .EfeitosExternosProvisionamentoTenantPort.Identidade(9, 1, 2, Etapa.ENVIAR_CONVITE);
        assertThrows(IllegalArgumentException.class, () ->
                AdaptadorObservacaoProvisionamentoMySql.identidadeEm(envio, Etapa.AGUARDAR_ACEITE));

        for (var etapa : new Etapa[]{Etapa.ENVIAR_CONVITE, Etapa.PROVISIONAR_ADMIN}) {
            var atual = AdaptadorObservacaoProvisionamentoMySql.identidadeEm(envio, etapa);
            var prova = AdaptadorObservacaoProvisionamentoMySql.identidadeProvaOnboarding(envio, Modalidade.ADOCAO);
            assertEquals(etapa, atual.etapa());
            assertEquals(Etapa.ENVIAR_CONVITE, envio.etapa());
            assertEquals(Etapa.CRIAR_BANCO, prova.etapa());
            assertEquals(envio, AdaptadorObservacaoProvisionamentoMySql.identidadeProvaOnboarding(
                    envio, Modalidade.CRIACAO));
            assertEquals(envio.tenantId(), atual.tenantId());
            assertEquals(envio.localizacaoId(), prova.localizacaoId());
        }
    }

    @Test
    void envioComIntencaoAnteriorNaoAutorizaNovoDespacho() {
        var anterior = new com.empresa.erp.domain.plataforma.tenant.repository
                .OperacaoProvisionamentoTenantPlataformaRepository.IntencaoEfeito(
                        new UUID(0, 9), 1, Instant.parse("2026-12-09T12:00:00Z"));
        assertFalse(AdaptadorObservacaoProvisionamentoMySql.podeAutorizarEnvio(true, anterior));
        assertFalse(AdaptadorObservacaoProvisionamentoMySql.podeAutorizarEnvio(false, null));
        assertTrue(AdaptadorObservacaoProvisionamentoMySql.podeAutorizarEnvio(true, null));
    }

    @Test
    void envioMantemAIdentidadeDoEfeitoSeparadaDaProvaDeAdocao() {
        var envio = new com.empresa.erp.domain.plataforma.tenant.provisionamento
                .EfeitosExternosProvisionamentoTenantPort.Identidade(9, 1, 2, Etapa.ENVIAR_CONVITE);
        var origem = AdaptadorObservacaoProvisionamentoMySql.identidadeProvaOnboarding(envio, Modalidade.ADOCAO);
        assertEquals(Etapa.CRIAR_BANCO, origem.etapa());
        assertEquals(envio.operacaoId(), origem.operacaoId());
        assertEquals(envio.tenantId(), origem.tenantId());
        assertEquals(envio.localizacaoId(), origem.localizacaoId());
        assertEquals(envio, AdaptadorObservacaoProvisionamentoMySql.identidadeProvaOnboarding(envio, Modalidade.CRIACAO));
        assertEquals(Etapa.ENVIAR_CONVITE, envio.etapa());
    }

    @Test
    void registroDoConviteUsaProvaDeOrigemSemMudarAIdentidadeDoEfeito() {
        var registro = new com.empresa.erp.domain.plataforma.tenant.provisionamento
                .EfeitosExternosProvisionamentoTenantPort.Identidade(9, 1, 2, Etapa.REGISTRAR_CONVITE);
        var origemAdocao = new com.empresa.erp.domain.plataforma.tenant.provisionamento
                .EfeitosExternosProvisionamentoTenantPort.Identidade(9, 1, 2, Etapa.CRIAR_BANCO);
        assertEquals(origemAdocao, AdaptadorObservacaoProvisionamentoMySql
                .identidadeProvaOnboarding(registro, Modalidade.ADOCAO));
        assertEquals(registro, AdaptadorObservacaoProvisionamentoMySql
                .identidadeProvaOnboarding(registro, Modalidade.CRIACAO));
        assertEquals(Etapa.REGISTRAR_CONVITE, registro.etapa());
    }

    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    void fonteProtegidaRecusaCaminhoRelativoEDiretorioGravavel(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path gravavel) {
        var relativa = java.nio.file.Path.of("evidencias");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> RegistroObservacaoProvisionamento.ArquivoProtegido.conferirDiretorioExterno(relativa));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> RegistroObservacaoProvisionamento.ArquivoProtegido.conferirDiretorioExterno(gravavel));
    }

    @Test
    void aceitaSomenteOsSchemasEmpresariaisNaInstanciaAutorizada() {
        assertTrue(observador.destinoPermitido("127.0.0.1", 63268, INSTANCIA, "erp_dpt_dev_a"));
        assertTrue(observador.destinoPermitido("127.0.0.1", 63268, INSTANCIA, "erp_dpt_dev_b"));
        assertFalse(observador.destinoPermitido("127.0.0.1", 63268, INSTANCIA, "erp_dpt_dev_central"));
        assertFalse(observador.destinoPermitido("127.0.0.1", 63267, INSTANCIA, "erp_dpt_dev_a"));
        assertFalse(observador.destinoPermitido("localhost", 63268, INSTANCIA, "erp_dpt_dev_a"));
        assertFalse(observador.destinoPermitido("127.0.0.1", 63268, new UUID(0, 0), "erp_dpt_dev_a"));
    }

    @Test
    void comprovacaoDeAdocaoNaoConfirmaCriacao() {
        var agora = Instant.now();
        var destino = new MetadadosConexaoTenant(1L, 2L, 3L, "dpt-dev.test", 63268,
                "erp_dpt_dev_a", "runtime-a", "20");
        var prova = new RegistroObservacaoProvisionamento.Evidencia(9L, 1L, 2L, 3L,
                INSTANCIA, "erp_dpt_dev_a", "observador-a", "observador@localhost",
                RegistroObservacaoProvisionamento.Comprovacao.ADOCAO_CONFIRMADA, new UUID(0, 1),
                new UUID(0, 2), 1L, agora.minusSeconds(1), agora.plusSeconds(60), null,
                new RegistroObservacaoProvisionamento.Observacao(1, "ADOCAO_MYSQL_DEV", true,
                        EstadoEfeito.CONCLUIDO_CONFIRMADO, "a".repeat(64)));
        assertEquals(EstadoEfeito.INDETERMINADO, AdaptadorObservacaoProvisionamentoMySql.observarAssinada(
                destino, prova, "ADOCAO_MYSQL_DEV", INSTANCIA, agora, System.nanoTime() + 1_000_000_000L));
    }

    @Test
    void exigeIntencaoComVinculoAoDespachoEAlvo() throws Exception {
        var agora = Instant.parse("2026-12-08T20:00:00Z");
        var identidade = new com.empresa.erp.domain.plataforma.tenant.provisionamento
                .EfeitosExternosProvisionamentoTenantPort.Identidade(9, 1, 2,
                        com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa.CRIAR_BANCO);
        String compromisso = "dpt:adotar-banco:v1:9:1:2:1:3:" + INSTANCIA + ":erp_dpt_dev_a";
        String chaveHex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(compromisso.getBytes(StandardCharsets.US_ASCII)));
        var chave = UUID.fromString(chaveHex.substring(0, 8) + "-" + chaveHex.substring(8, 12)
                + "-" + chaveHex.substring(12, 16) + "-" + chaveHex.substring(16, 20)
                + "-" + chaveHex.substring(20, 32));
        var prova = new RegistroObservacaoProvisionamento.Evidencia(9, 1, 2, 3,
                INSTANCIA, "erp_dpt_dev_a", "observador-a", "observador@localhost",
                RegistroObservacaoProvisionamento.Comprovacao.ADOCAO_CONFIRMADA, new UUID(0, 1),
                chave, 1, agora.minusSeconds(1), agora.plusSeconds(60), null,
                new RegistroObservacaoProvisionamento.Observacao(1, "ADOCAO_MYSQL_DEV", true,
                        EstadoEfeito.CONCLUIDO_CONFIRMADO, "a".repeat(64)));
        var intencao = new com.empresa.erp.domain.plataforma.tenant.repository
                .OperacaoProvisionamentoTenantPlataformaRepository.IntencaoEfeito(chave, 2, agora.minusSeconds(5));
        var autorizada = new com.empresa.erp.domain.plataforma.tenant.repository
                .OperacaoProvisionamentoTenantPlataformaRepository.IntencaoEfeito(chave, 1, agora.minusSeconds(5));
        assertTrue(observador.correspondeAoDespacho(prova, identidade, autorizada,
                "127.0.0.1", 63268, 3, "erp_dpt_dev_a", agora));
        assertFalse(observador.correspondeAoDespacho(prova, identidade, autorizada,
                "127.0.0.1", 63268, 3, "erp_dpt_dev_b", agora));
        assertFalse(observador.correspondeAoDespacho(prova, identidade, autorizada,
                "127.0.0.1", 63268, 3, "erp_dpt_dev_a", agora.plusSeconds(60)));
        assertFalse(autorizada.vinculada(identidade, 3, INSTANCIA, "erp_dpt_dev_a"));
        assertFalse(autorizada.vinculadaAdocao(identidade, 3, INSTANCIA, "erp_dpt_dev_b"));
        assertFalse(observador.correspondeAoDespacho(prova, identidade, intencao,
                "127.0.0.1", 63268, 3, "erp_dpt_dev_a", agora));
    }

    @Test
    void preConviteDeAdocaoExigeDigestEConferenciaDosDados() throws Exception {
        String digest = "a".repeat(64);
        for (var etapa : new Etapa[]{Etapa.PREPARAR_DADOS, Etapa.VALIDAR_PRE_CONVITE, Etapa.REGISTRAR_CONVITE, Etapa.ENVIAR_CONVITE, Etapa.PROVISIONAR_ADMIN, Etapa.VALIDAR_FINAL}) {
            assertTrue(AdaptadorObservacaoProvisionamentoMySql.conferirHistoricoEDadosAdocao(
                    etapa, digest, digest, null, fonte -> true));
            assertFalse(AdaptadorObservacaoProvisionamentoMySql.conferirHistoricoEDadosAdocao(
                    etapa, digest, digest, null, fonte -> false));
            assertFalse(AdaptadorObservacaoProvisionamentoMySql.conferirHistoricoEDadosAdocao(
                    etapa, digest, "b".repeat(64), null, fonte -> {
                        throw new AssertionError("Digest divergente deve bloquear a conferência dos dados.");
                    }));
        }
        assertTrue(AdaptadorObservacaoProvisionamentoMySql.conferirHistoricoEDadosAdocao(
                Etapa.APLICAR_MIGRATIONS, digest, digest, null, fonte -> {
                    throw new AssertionError("O checkpoint de migrations não confere dados iniciais.");
                }));
    }

    @Test
    void adocaoVedaDespachosMutantesDasTresEtapasIniciais() {
        for (var etapa : new Etapa[]{Etapa.CRIAR_BANCO, Etapa.PREPARAR_CREDENCIAIS, Etapa.APLICAR_MIGRATIONS}) {
            assertTrue(Modalidade.ADOCAO.bloqueiaDespacho(etapa));
            assertFalse(Modalidade.CRIACAO.bloqueiaDespacho(etapa));
        }
        assertFalse(Modalidade.ADOCAO.bloqueiaDespacho(Etapa.REGISTRAR_CONVITE));
    }
    @Test
    void exigeFonteAssinadaExclusivaDaAdocaoDev() {
        var ambiente = new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.tenant.adocao-dev.habilitada", "true")
                .withProperty("app.tenant.provisionamento.observacao.fonte", "ASSINADA")
                .withProperty("app.tenant.provisionamento.observacao.origem-assinada", "ADOCAO_MYSQL_DEV")
                .withProperty("server.address", "127.0.0.1")
                .withProperty("app.datasource.plataforma.url", "jdbc:mysql://127.0.0.1:63268/erp_dpt_dev_central")
                .withProperty("app.datasource.plataforma.username", "dpt_dev_rt_c")
                .withProperty("app.datasource.plataforma.hikari.data-source-properties[sslMode]", "VERIFY_IDENTITY");
        ambiente.setActiveProfiles("dev");
        var diretorio = java.nio.file.Path.of("adocao-dev-63268");
        ConfiguracaoObservacaoDesenvolvimento
                .validarFonteAdocao(ambiente, diretorio);

        for (var propriedade : java.util.Map.of(
                "app.tenant.provisionamento.observacao.fonte", "VISAO_MYSQL",
                "app.tenant.provisionamento.observacao.origem-assinada", "P03",
                "app.tenant.isolado.p03-63267", "true",
                "app.datasource.plataforma.url", "jdbc:mysql://127.0.0.1:63267/erp_dpt_dev_central",
                "app.datasource.plataforma.hikari.data-source-properties[sslMode]", "REQUIRED").entrySet()) {
            String valor = ambiente.getProperty(propriedade.getKey(), "false");
            ambiente.setProperty(propriedade.getKey(), propriedade.getValue());
            org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () ->
                    ConfiguracaoObservacaoDesenvolvimento
                            .validarFonteAdocao(ambiente, diretorio));
            ambiente.setProperty(propriedade.getKey(), valor);
        }
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () ->
                ConfiguracaoObservacaoDesenvolvimento
                        .validarFonteAdocao(ambiente, java.nio.file.Path.of("p03")));
        ambiente.setActiveProfiles("dev", "prod");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () ->
                ConfiguracaoObservacaoDesenvolvimento
                        .validarFonteAdocao(ambiente, diretorio));
    }
    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    void fonteAdocaoExigeMarcadorDoLauncher() {
        for (boolean launcherDev : new boolean[]{false, true}) {
            try (var contexto = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
                contexto.getEnvironment().setActiveProfiles("dev");
                contexto.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(
                        "observacao-dev", java.util.Map.of("app.tenant.adocao-dev.observacao-assinada", "true")));
                if (launcherDev) {
                    contexto.getBeanFactory().registerSingleton("launcherDev", new com.empresa.erp.ApplicationDptDesenvolvimento());
                }
                contexto.addBeanFactoryPostProcessor(fabrica -> {
                    if (fabrica.containsBeanDefinition("observacaoProvisionamentoMySql")) {
                        fabrica.getBeanDefinition("observacaoProvisionamentoMySql").setLazyInit(true);
                    }
                });
                contexto.register(FonteAssinadaAdocaoDev.class);
                contexto.refresh();
                assertEquals(launcherDev, contexto.containsBeanDefinition("observacaoProvisionamentoMySql"));
            }
        }
    }
    @Test
    void fonteEmMemoriaExigeChaveFixadaEManifestoDaMesmaOperacao() throws Exception {
        var gerador = java.security.KeyPairGenerator.getInstance("Ed25519");
        var chave = gerador.generateKeyPair();
        var outra = gerador.generateKeyPair();
        var codificador = java.util.Base64.getEncoder();
        var fonte = new MemoriaAdocaoDev(
                codificador.encodeToString(chave.getPublic().getEncoded()));
        var destino = new com.empresa.erp.domain.plataforma.tenant.provisionamento
                .EfeitosExternosProvisionamentoTenantPort.Identidade(1, 1, 1, Etapa.CRIAR_BANCO);
        var cruzado = new com.empresa.erp.domain.plataforma.tenant.provisionamento
                .EfeitosExternosProvisionamentoTenantPort.Identidade(1, 2, 3, Etapa.CRIAR_BANCO);
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var documento = json.createObjectNode();
        documento.put("operacaoId", 1).put("tenantId", 1).put("localizacaoId", 1).put("servidorId", 1)
                .put("geracaoDespacho", 1).put("chaveIntencao", new UUID(0, 3).toString())
                .put("recursoId", new UUID(0, 4).toString()).put("servidorUuid", INSTANCIA.toString())
                .put("banco", "erp_dpt_dev_a").put("referenciaObservador", "obs-a")
                .put("contaObservador", "leitor_a@localhost");
        String digest = "a".repeat(64);
        var manifesto = json.writeValueAsBytes(documento.deepCopy().put("endereco", "127.0.0.1")
                .put("porta", 63268).put("historicoFlywaySha256", digest));
        var agora = Instant.now();
        documento.put("comprovacao", "ADOCAO_CONFIRMADA")
                .put("atestadoEm", agora.minusSeconds(1).toString()).put("validoAte", agora.plusSeconds(60).toString());
        documento.putObject("observacao").put("versao", 1).put("origem", "ADOCAO_MYSQL_DEV")
                .put("inventarioCompleto", true).put("resultado", "CONCLUIDO_CONFIRMADO")
                .put("manifestoSha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(manifesto)));
        var bytes = json.writeValueAsBytes(documento);
        var assinador = java.security.Signature.getInstance("Ed25519");
        assinador.initSign(outra.getPrivate());
        assinador.update(bytes);
        var indevida = assinador.sign();
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> fonte.receber(destino, bytes, indevida, manifesto));
        assinador.initSign(chave.getPrivate());
        assinador.update(bytes);
        var valida = assinador.sign();
        var adulterado = manifesto.clone();
        adulterado[0] ^= 1;
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> fonte.receber(destino, bytes, valida, adulterado));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> fonte.receber(cruzado, bytes, valida, manifesto));
        var prova = RegistroObservacaoProvisionamento.ArquivoProtegido
                .verificar(bytes, valida, chave.getPublic(), destino, agora).orElseThrow();
        assertEquals(digest, RegistroObservacaoProvisionamento.ArquivoProtegido
                .digestManifesto(prova, manifesto).orElseThrow());
        assertTrue(RegistroObservacaoProvisionamento.ArquivoProtegido
                .digestManifesto(prova, adulterado).isEmpty());
        fonte.receber(destino, bytes, valida, manifesto);
        fonte.receber(destino, bytes, valida, manifesto);
        assertEquals(digest, fonte.digestFlyway(destino).orElseThrow());
        assertTrue(fonte.consultar(cruzado).isEmpty());
    }
    @Test
    void credencialEfemeraConfereReferenciaContaEVersaoDaExecucao() {
        var credenciais = new MemoriaRuntimeAdocaoDev();
        String a = "dpt:dev:63268:runtime:a";
        String b = "dpt:dev:63268:runtime:b";
        var runtimeA = new CredencialBancoTenant("dpt_dev_rt_a", "sintetica", "execucao-1");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> credenciais.admitir(b, runtimeA));
        credenciais.admitir(a, runtimeA);
        assertTrue(credenciais.confirmarAutorizacao(a, "execucao-1"));
        assertFalse(credenciais.confirmarAutorizacao(a, "execucao-2"));
        assertFalse(credenciais.confirmarAutorizacao(b, "execucao-1"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> credenciais.admitir(a, runtimeA));
    }
}
