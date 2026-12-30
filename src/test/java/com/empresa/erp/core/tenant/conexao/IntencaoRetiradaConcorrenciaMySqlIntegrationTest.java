package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.FonteInventario;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.Inventario;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.Propriedade;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoRetiradaEncerramentoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Alvo;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Recurso;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Situacao;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Tipo;
import com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant.Efeito;
import com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant.Resultado;
import com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant.RetiradaIntegracao;
import com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant.RevogacaoAutorizacaoOperacional;

import jakarta.servlet.Filter;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.tenant.isolado.execucao-autorizada=false")
@Import(ConfiguracaoRetiradaEncerramentoTenant.class)
@EnabledIfEnvironmentVariable(named = "DPT_IT_ENCERRAMENTO_CONCORRENCIA", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class IntencaoRetiradaConcorrenciaMySqlIntegrationTest {

    @Autowired private Environment ambiente;
    @Autowired private WebApplicationContext contexto;
    @Autowired @Qualifier("springSecurityFilterChain") private Filter filtro;
    @MockitoBean private FonteInventario inventario;
    @MockitoBean private RetiradaIntegracao integracoes;
    @MockitoBean private RevogacaoAutorizacaoOperacional credenciais;

    @Test
    void somenteOPrimeiroDespachoSaiAposCommitDaIntencaoEAuditoria() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        long revisao = numero("REVISAO");
        String host = entrada("HOST");
        String token = entrada("TOKEN");
        String referencia = entrada("RECURSO");
        assertTrue(host.matches("[a-z0-9.-]+") && referencia.matches("[A-Za-z0-9._:-]{1,128}"));
        when(inventario.observarInventario(any())).thenAnswer(chamada -> {
            Alvo alvo = chamada.getArgument(0);
            return new Inventario(alvo, true, List.of(new Propriedade(alvo.tenant(), alvo.localizacao(), false,
                    new Recurso(Tipo.INTEGRACAO, referencia, Situacao.PENDENTE, null))));
        });
        var despachou = new CountDownLatch(1);
        var liberar = new CountDownLatch(1);
        when(integracoes.retirar(any())).thenAnswer(chamada -> {
            conferirIntencaoVisivel(tenant, revisao + 1);
            despachou.countDown();
            assertTrue(liberar.await(5, TimeUnit.SECONDS));
            return new Efeito(Resultado.CONFIRMADO, "a".repeat(64));
        });
        var mvc = MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build();
        String rota = "/plataforma/tenant/{tenant}/encerramento/revisoes/{revisao}/recursos/INTEGRACAO/{referencia}/retirada";
        java.util.concurrent.Callable<Integer> requisicao = () -> mvc.perform(post(rota, tenant, revisao, referencia)
                .secure(true).header("Host", host).header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus();
        var pool = Executors.newSingleThreadExecutor();
        try {
            var primeiro = pool.submit(requisicao);
            assertTrue(despachou.await(8, TimeUnit.SECONDS));
            assertEquals(409, requisicao.call());
            liberar.countDown();
            assertEquals(200, primeiro.get(8, TimeUnit.SECONDS));
            verify(integracoes).retirar(any());
            org.mockito.Mockito.verifyNoInteractions(credenciais);
        } finally {
            liberar.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(8, TimeUnit.SECONDS));
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_ENCERRAMENTO_RECUPERACAO", matches = "true")
    void observaUmaIntencaoExpiradaSemRedisparar() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("RECUPERACAO_TENANT");
        long revisao = numero("RECUPERACAO_REVISAO");
        String referencia = entrada("RECUPERACAO_RECURSO");
        String host = entrada("HOST");
        assertTrue(host.matches("[a-z0-9.-]+") && referencia.matches("[A-Za-z0-9._:-]{1,128}"));
        when(inventario.observarInventario(any())).thenAnswer(chamada -> {
            Alvo alvo = chamada.getArgument(0);
            return new Inventario(alvo, true, List.of(new Propriedade(alvo.tenant(), alvo.localizacao(), false,
                    new Recurso(Tipo.INTEGRACAO, referencia, Situacao.INDETERMINADO, null))));
        });
        java.util.UUID chave = java.util.UUID.fromString(entrada("RECUPERACAO_CHAVE"));
        conferirIntencaoExpirada(tenant, chave);
        when(integracoes.observar(any())).thenAnswer(chamada -> {
            com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant.Intencao intencao =
                    chamada.getArgument(0);
            assertEquals(chave, intencao.chave());
            org.junit.jupiter.api.Assertions.assertFalse(intencao.autorizaDespacho());
            return new Efeito(Resultado.CONFIRMADO, "b".repeat(64));
        });
        var mvc = MockMvcBuilders.webAppContextSetup(contexto).addFilters(filtro).build();
        var resposta = mvc.perform(post(
                "/plataforma/tenant/{tenant}/encerramento/revisoes/{revisao}/recursos/INTEGRACAO/{referencia}/retirada",
                tenant, revisao, referencia).secure(true).header("Host", host).header("Authorization", "Bearer " + entrada("TOKEN")))
                .andReturn().getResponse();
        assertEquals(200, resposta.getStatus());
        verify(integracoes).observar(any());
        verify(integracoes, org.mockito.Mockito.never()).retirar(any());
    }

    private static void conferirIntencaoExpirada(long tenant, java.util.UUID chave) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT COUNT(*) FROM tenant_encerramento e
                        JOIN tenant_encerramento_recurso r ON r.operacao_id = e.id
                        WHERE e.tenant_id = ? AND r.chave_despacho = UNHEX(REPLACE(?, '-', ''))
                          AND r.estado_despacho = 'RESERVADO' AND r.despacho_expira_em <= UTC_TIMESTAMP(6)
                        """)) {
            consulta.setQueryTimeout(3);
            consulta.setLong(1, tenant);
            consulta.setString(2, chave.toString());
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(1, linhas.getLong(1), "Use uma intenção realmente expirada na fixture.");
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao observar a expiração da intenção.");
        }
    }

    private static void conferirIntencaoVisivel(long tenant, long revisao) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT COUNT(*) FROM tenant_encerramento e
                        JOIN tenant_encerramento_recurso r ON r.operacao_id = e.id
                        JOIN tenant_encerramento_evento a ON a.operacao_id = r.operacao_id
                          AND a.revisao_operacao = r.revisao_despacho AND a.tipo = 'RETIRADA_RESERVADA'
                        WHERE e.tenant_id = ? AND a.revisao_operacao = ?
                          AND r.estado_despacho = 'RESERVADO' AND r.chave_despacho IS NOT NULL
                        """)) {
            consulta.setQueryTimeout(3);
            consulta.setLong(1, tenant);
            consulta.setLong(2, revisao);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(1, linhas.getLong(1));
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha ao observar a intenção já confirmada.");
        }
    }

    private static long numero(String campo) {
        String valor = entrada(campo);
        assertTrue(valor.matches("[1-9][0-9]{0,17}"));
        return Long.parseLong(valor);
    }

    private static String entrada(String campo) {
        return OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_ENCERRAMENTO_CONCORRENCIA_" + campo);
    }
}
