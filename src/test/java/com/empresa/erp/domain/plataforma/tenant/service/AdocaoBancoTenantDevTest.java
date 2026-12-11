package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.time.LocalDateTime;
import java.time.Instant;
import java.util.List;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Posse;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class AdocaoBancoTenantDevTest {
    private final ConfiguracaoAdocaoBancoTenantDev configuracao = new ConfiguracaoAdocaoBancoTenantDev();

    @Test
    void rejeitaPerfilMistoMesmoComDestinoDeDesenvolvimento() {
        var ambiente = ambienteDev();
        ambiente.setActiveProfiles("dev", "prod");
        assertThrows(IllegalStateException.class, () -> configuracao.cadastroInicialAdocaoDev(ambiente, null, null));
    }

    @Test
    void rejeitaDestinoDiferenteOuTlsSemConferenciaDaIdentidade() {
        var outroDestino = ambienteDev().withProperty("app.datasource.plataforma.url",
                "jdbc:mysql://127.0.0.1:3306/erp_dpt_dev_central");
        var tlsIncompativel = ambienteDev()
                .withProperty("app.datasource.plataforma.hikari.data-source-properties[sslMode]", "REQUIRED");
        assertThrows(IllegalStateException.class, () -> configuracao.cadastroInicialAdocaoDev(outroDestino, null, null));
        assertThrows(IllegalStateException.class, () -> configuracao.cadastroInicialAdocaoDev(tlsIncompativel, null, null));
    }

    @Test
    void rejeitaChaveVaziaAntesDeConsultarOCatalogo() {
        var cadastro = new ConfiguracaoAdocaoBancoTenantDev.CadastroInicial(null, new java.util.Properties());
        assertThrows(IllegalArgumentException.class, () -> cadastro.cadastrar(new UUID(0, 0), "dpt-dev.test"));
    }

    @Test
    void rejeitaContaDeCadastroComoRuntime() {
        var ambiente = ambienteDev().withProperty("app.datasource.plataforma.username", "dpt_dev_cadastro");
        assertThrows(IllegalStateException.class, () -> configuracao.cadastroInicialAdocaoDev(ambiente, null, null));
    }

    @Test
    void habilitacaoRequerComposicaoDedicada() {
        var cadastro = new ConfiguracaoAdocaoBancoTenantDev.CadastroInicial(null, new java.util.Properties());
        assertThrows(IllegalStateException.class, () -> cadastro.habilitar(UUID.randomUUID()));
    }

    @Test
    void aceitaSomenteOsParesDoCadastroAuditado() {
        assertTrue(ConfiguracaoAdocaoBancoTenantDev.parAutorizado(1, "erp_dpt_dev_a", 1, 2));
        assertTrue(ConfiguracaoAdocaoBancoTenantDev.parAutorizado(2, "erp_dpt_dev_b", 1, 2));
        assertFalse(ConfiguracaoAdocaoBancoTenantDev.parAutorizado(1, "erp_dpt_dev_b", 1, 2));
        assertFalse(ConfiguracaoAdocaoBancoTenantDev.parAutorizado(2, "erp_dpt_dev_a", 1, 2));
        assertFalse(ConfiguracaoAdocaoBancoTenantDev.parAutorizado(1, "erp_dpt_dev_a", 1, 1));
    }

    @Test
    void posseAtualReaproveitaDespachoDaGeracaoOriginal() throws Exception {
        var sessao = mock(EntityManager.class);
        var operacoes = new OperacaoProvisionamentoTenantPlataformaRepository();
        ReflectionTestUtils.setField(operacoes, "entityManager", sessao);
        var executor = UUID.randomUUID();
        var alvo = new Identidade(1, 1, 1, Etapa.CRIAR_BANCO);
        var instancia = UUID.fromString("9ad6808a-f33d-11f1-bc95-f854f684813e");
        var revisao = LocalDateTime.parse("2026-12-09T12:00:00");
        var posse = new Posse(1, executor, 2, Etapa.CRIAR_BANCO);
        var marco = mock(Query.class, RETURNS_SELF);
        byte[] executorBinario = java.nio.ByteBuffer.allocate(16)
                .putLong(executor.getMostSignificantBits()).putLong(executor.getLeastSignificantBits()).array();
        when(marco.getSingleResultOrNull()).thenReturn(
                new Object[]{"EM_EXECUCAO", "CRIAR_BANCO", 2L, executorBinario, null});
        when(sessao.createNativeQuery(argThat(sql -> sql != null && sql.contains("SELECT estado, etapa") && sql.endsWith(" FOR UPDATE"))))
                .thenReturn(marco);
        var escopo = mock(Query.class, RETURNS_SELF);
        when(sessao.createNativeQuery(argThat(sql -> sql != null && sql.contains("modalidade = 'ADOCAO'") && sql.contains("tenant_cadastro_inicial_evento"))))
                .thenReturn(escopo);
        var evento = mock(Query.class, RETURNS_SELF);
        var digest = java.security.MessageDigest.getInstance("SHA-256").digest(
                ("dpt:adotar-banco:v1:1:1:1:1:1:" + instancia + ":erp_dpt_dev_a")
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        when(sessao.createNativeQuery(argThat(sql -> sql != null && sql.contains("SELECT evento.chave_evento")))).thenReturn(evento);
        when(evento.getSingleResultOrNull()).thenReturn(new Object[]{
                java.util.Arrays.copyOf(digest, 16), 1L, "2026-12-09 11:00:00"});

        when(escopo.getResultList()).thenReturn(List.of());
        assertTrue(operacoes.reservarDespachoAdocao(alvo, posse, revisao, 1, instancia, "erp_dpt_dev_a").isEmpty());
        verify(evento, never()).getSingleResultOrNull();
        when(escopo.getResultList()).thenReturn(List.of(1));
        var despacho = operacoes.reservarDespachoAdocao(alvo, posse, revisao, 1, instancia, "erp_dpt_dev_a").orElseThrow();
        assertEquals(1L, despacho.geracao());
        assertEquals(Instant.parse("2026-12-09T11:00:00Z"), despacho.ocorridoEm());
        assertTrue(despacho.vinculadaAdocao(alvo, 1, instancia, "erp_dpt_dev_a"));
        assertTrue(operacoes.reservarDespachoAdocao(alvo, posse, revisao, 1, instancia, "erp_dpt_dev_b").isEmpty());
        verify(sessao, never()).persist(any());

        var digestNovo = java.security.MessageDigest.getInstance("SHA-256").digest(
                ("dpt:adotar-banco:v1:1:1:1:2:1:" + instancia + ":erp_dpt_dev_a")
                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        when(evento.getSingleResultOrNull()).thenReturn(null,
                (Object) new Object[]{java.util.Arrays.copyOf(digestNovo, 16), 2L, "2026-12-09 12:00:01"});
        var primeira = operacoes.reservarDespachoAdocao(alvo, posse, revisao, 1, instancia, "erp_dpt_dev_a").orElseThrow();
        assertEquals(2L, primeira.geracao());
        assertEquals(primeira, operacoes.reservarDespachoAdocao(alvo, posse, revisao, 1, instancia, "erp_dpt_dev_a").orElseThrow());
        verify(sessao, times(1)).persist(any());
        verify(escopo, atLeastOnce()).setParameter("id", 1L);
    }

    @Test
    void retomadaRecusaOperacaoForaDoEscopoAntesDeConsultarSessao() {
        var sessao = mock(EntityManager.class);
        var repositorio = new OperacaoProvisionamentoTenantPlataformaRepository();
        assertThrows(IllegalStateException.class, () -> repositorio.retomarEReservarAdocaoDev(sessao, 3, 1));
        verifyNoInteractions(sessao);
    }

    @Test
    void retomadaRecusaOperadorSemAutoridadeAntesDeConsultarSessao() {
        var sessao = mock(EntityManager.class);
        var origem = mock(com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.class);
        when(origem.getOrigem()).thenReturn(
                com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem.PLATAFORMA);
        var reconciliacao = new ReconciliacaoProvisionamentoTenantService(origem, null, null,
                mock(org.springframework.transaction.PlatformTransactionManager.class));
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> reconciliacao.retomarAdocaoDev(sessao, 1));
        verifyNoInteractions(sessao);
    }

    @Test
    void atribuicaoEAssociacaoUsamAMesmaSessaoSegregada() {
        var sessao = mock(EntityManager.class);
        var atribuicoes = mock(AtribuicaoAutoridadeTenantService.class);
        var associacoes = mock(AssociacaoOperadorTenantService.class);
        var autoridade = AtribuicaoAutoridadeTenantService.AutoridadeOperacional.RECONCILIAR;
        var comando = new ConfiguracaoAdocaoBancoTenantDev.ComandoAutoridades(null, atribuicoes, associacoes);
        when(atribuicoes.atribuir(sessao, 3, autoridade)).thenReturn(AtribuicaoAutoridadeTenantService.Resultado.INELEGIVEL);
        assertThrows(IllegalStateException.class, () -> comando.atribuirEAssociar(sessao));
        verifyNoInteractions(associacoes);

        when(atribuicoes.atribuir(sessao, 3, autoridade)).thenReturn(AtribuicaoAutoridadeTenantService.Resultado.ATRIBUIDA);
        when(associacoes.associar(sessao, 3, 3)).thenReturn(AssociacaoOperadorTenantService.Resultado.ASSOCIADO);
        comando.atribuirEAssociar(sessao);
        verify(associacoes).associar(sessao, 3, 3);
    }

    @Test
    void checkpointInvalidoNaoReabrePrazoNemAlteraOperacao() {
        var sessao = mock(EntityManager.class);
        var repositorio = new OperacaoProvisionamentoTenantPlataformaRepository();
        assertThrows(IllegalStateException.class, () -> repositorio.prepararCheckpointAdocaoDev(sessao, 9));
        assertThrows(IllegalStateException.class,
                () -> repositorio.confirmarCheckpointAdocaoDev(sessao, null, 3, () -> false));
        verifyNoInteractions(sessao);
    }

    private static MockEnvironment ambienteDev() {
        var ambiente = new MockEnvironment()
                .withProperty("app.datasource.plataforma.url", "jdbc:mysql://127.0.0.1:63268/erp_dpt_dev_central")
                .withProperty("app.datasource.plataforma.hikari.data-source-properties[sslMode]", "VERIFY_IDENTITY");
        ambiente.withProperty("app.datasource.plataforma.username", "dpt_dev_rt_c")
                .withProperty("server.address", "127.0.0.1")
                .withProperty("app.tenant.dev.somente-plataforma", "true")
                .withProperty("app.datasource.plataforma.hikari.data-source-properties[fallbackToSystemTrustStore]", "false")
                .withProperty("app.datasource.plataforma.hikari.data-source-properties[trustCertificateKeyStoreType]", "PKCS12");
        ambiente.setActiveProfiles("dev");
        return ambiente;
    }
}
