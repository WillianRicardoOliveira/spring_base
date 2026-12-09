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
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import org.junit.jupiter.api.Test;

class ObservadorAdocaoBancoTenantTest {
    private static final UUID INSTANCIA = UUID.fromString("9ad6808a-f33d-11f1-bc95-f854f684813e");
    private final ObservadorAdocaoBancoTenant observador = new ObservadorAdocaoBancoTenant();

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
        assertFalse(autorizada.vinculada(identidade, 3, INSTANCIA, "erp_dpt_dev_a"));
        assertFalse(autorizada.vinculadaAdocao(identidade, 3, INSTANCIA, "erp_dpt_dev_b"));
        assertFalse(observador.correspondeAoDespacho(prova, identidade, intencao,
                "127.0.0.1", 63268, 3, "erp_dpt_dev_a", agora));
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
        AdaptadorObservacaoProvisionamentoMySql.ConfiguracaoObservacaoDesenvolvimento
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
                    AdaptadorObservacaoProvisionamentoMySql.ConfiguracaoObservacaoDesenvolvimento
                            .validarFonteAdocao(ambiente, diretorio));
            ambiente.setProperty(propriedade.getKey(), valor);
        }
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () ->
                AdaptadorObservacaoProvisionamentoMySql.ConfiguracaoObservacaoDesenvolvimento
                        .validarFonteAdocao(ambiente, java.nio.file.Path.of("p03")));
        ambiente.setActiveProfiles("dev", "prod");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () ->
                AdaptadorObservacaoProvisionamentoMySql.ConfiguracaoObservacaoDesenvolvimento
                        .validarFonteAdocao(ambiente, diretorio));
    }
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
                contexto.register(AdaptadorObservacaoProvisionamentoMySql.FonteAssinadaAdocaoDev.class);
                contexto.refresh();
                assertEquals(launcherDev, contexto.containsBeanDefinition("observacaoProvisionamentoMySql"));
            }
        }
    }
}
