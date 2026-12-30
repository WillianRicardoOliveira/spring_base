package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.core.tenant.conexao.OnboardingMySqlIsoladoFixture;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Finalidade;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Trilha;
import com.empresa.erp.domain.plataforma.tenant.service.RegistroConsultaAuditoriaTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.RegistroConsultaAuditoriaTenant.Resultado;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.tenant.isolado.execucao-autorizada=false")
@EnabledIfEnvironmentVariable(named = "DPT_IT_AUDITORIA_CONSULTA_PERSISTENCIA", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class AuditoriaConsultaPreservacaoMySqlIntegrationTest {
    @Autowired private Environment ambiente;
    @Autowired private ContextoOrigemPersistencia origem;
    @Autowired private RegistroConsultaAuditoriaMySql diario;
    @Autowired private RegistroPreservacaoAuditoriaTenant preservacao;
    @Autowired private RegistroEscopoConsultaAuditoriaMySql escopos;
    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("plataformaTransactionManager")
    private org.springframework.transaction.PlatformTransactionManager plataforma;
    @jakarta.persistence.PersistenceContext(unitName = "plataforma")
    private jakarta.persistence.EntityManager central;

    @Test
    void concessaoRevogadaNaoPodeSerSubstituidaNaMesmaConsulta() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long auditor = numero("ATOR");
        long gestor = numero("GESTOR_ESCOPO");
        long tenant = numero("TENANT");
        long outro = numero("OUTRO_TENANT");
        assertNotEquals(tenant, outro);
        assertNotEquals(gestor, auditor);
        var original = UUID.randomUUID();
        var nova = UUID.randomUUID();
        var correlacao = UUID.randomUUID();
        var inicio = Instant.parse("2026-01-01T00:00:00Z");
        var escopo = escopo(auditor, tenant, inicio, Instant.now()
                .truncatedTo(java.time.temporal.ChronoUnit.SECONDS).plusSeconds(120));
        var tx = new org.springframework.transaction.support.TransactionTemplate(plataforma);
        tx.setTimeout(5);

        assertFalse(comOperador(gestor, AutorizacaoConsultaAuditoriaTenant.GERIR_ESCOPO, () ->
                escopos.conceder(UUID.randomUUID(), escopo(gestor, tenant, inicio, escopo.validoAte()), 10)));
        assertTrue(comOperador(gestor, AutorizacaoConsultaAuditoriaTenant.GERIR_ESCOPO, () ->
                escopos.conceder(original, escopo, 10) && escopos.conceder(original, escopo, 10)));

        var decisao = evento(correlacao, auditor, tenant, Resultado.AUTORIZADA, original);
        var resposta = evento(correlacao, auditor, tenant, Resultado.RESPOSTA_PREPARADA, original);
        assertTrue(comOperador(auditor, AutorizacaoConsultaAuditoriaTenant.CONSULTAR, () ->
                Boolean.TRUE.equals(tx.execute(status -> escopos.vigenteSobBloqueio(decisao)))));
        assertFalse(comOperador(auditor, AutorizacaoConsultaAuditoriaTenant.CONSULTAR, () ->
                Boolean.TRUE.equals(tx.execute(status -> escopos.vigenteSobBloqueio(
                        evento(correlacao, auditor, outro, Resultado.RESPOSTA_PREPARADA, original))))));

        var revogacao = UUID.randomUUID();
        assertTrue(comOperador(gestor, AutorizacaoConsultaAuditoriaTenant.GERIR_ESCOPO, () ->
                escopos.revogar(revogacao, tenant, original) && escopos.revogar(revogacao, tenant, original)
                && escopos.conceder(nova, escopo, 10)));
        assertFalse(comOperador(auditor, AutorizacaoConsultaAuditoriaTenant.CONSULTAR, () ->
                Boolean.TRUE.equals(tx.execute(status -> escopos.vigenteSobBloqueio(resposta)))));
        assertTrue(comOperador(auditor, AutorizacaoConsultaAuditoriaTenant.CONSULTAR, () ->
                Boolean.TRUE.equals(tx.execute(status -> escopos.vigenteSobBloqueio(
                        evento(UUID.randomUUID(), auditor, tenant, Resultado.AUTORIZADA, nova))))));
        // A fixture não fornece testemunho independente, mesmo quando a concessão local é válida.
        assertFalse(comOperador(auditor, AutorizacaoConsultaAuditoriaTenant.CONSULTAR, () ->
                diario.registrar(evento(UUID.randomUUID(), auditor, tenant, Resultado.AUTORIZADA, nova))));
    }

    @Test
    void recusaConcessaoExpiradaAntesDePersistir() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        var inicio = Instant.parse("2026-01-01T00:00:00Z");
        var expirado = escopo(numero("ATOR"), numero("TENANT"), inicio, inicio);
        assertFalse(comOperador(numero("GESTOR_ESCOPO"), AutorizacaoConsultaAuditoriaTenant.GERIR_ESCOPO,
                () -> escopos.conceder(UUID.randomUUID(), expirado, 10)));
    }

    @Test
    @org.junit.jupiter.api.Timeout(40)
    void concessaoValidaExpiraAntesDaRespostaPeloRelogioMysql() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long auditor = numero("ATOR");
        long tenant = numero("TENANT");
        long gestor = numero("GESTOR_ESCOPO");
        var tx = new org.springframework.transaction.support.TransactionTemplate(plataforma);
        tx.setTimeout(5);
        var agoraBanco = tx.execute(status -> ((Number) central.createNativeQuery("SELECT UNIX_TIMESTAMP()")
                .getSingleResult()).longValue());
        var validade = Instant.ofEpochSecond(agoraBanco).plusSeconds(12);
        var inicio = Instant.parse("2026-01-01T00:00:00Z");
        var concessao = UUID.randomUUID();
        var correlacao = UUID.randomUUID();
        assertTrue(comOperador(gestor, AutorizacaoConsultaAuditoriaTenant.GERIR_ESCOPO, () ->
                escopos.conceder(concessao, escopo(auditor, tenant, inicio, validade), 10)));
        assertTrue(comOperador(auditor, AutorizacaoConsultaAuditoriaTenant.CONSULTAR, () ->
                Boolean.TRUE.equals(tx.execute(status -> escopos.vigenteSobBloqueio(
                        evento(correlacao, auditor, tenant, Resultado.AUTORIZADA, concessao))))));

        long prazo = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(25);
        boolean expirou = false;
        while (!expirou && System.nanoTime() < prazo) {
            expirou = Boolean.TRUE.equals(tx.execute(status -> ((Number) central.createNativeQuery("SELECT UNIX_TIMESTAMP()")
                    .getSingleResult()).longValue() >= validade.getEpochSecond()));
            if (!expirou) {
                Thread.sleep(100);
            }
        }
        assertTrue(expirou, "O relogio do MySQL deve alcancar a validade no prazo.");
        assertFalse(comOperador(auditor, AutorizacaoConsultaAuditoriaTenant.CONSULTAR, () ->
                Boolean.TRUE.equals(tx.execute(status -> escopos.vigenteSobBloqueio(
                        evento(correlacao, auditor, tenant, Resultado.RESPOSTA_PREPARADA, concessao))))));
    }

    private static AutorizacaoConsultaAuditoriaTenant.Escopo escopo(long ator, long tenant, Instant inicio, Instant validade) {
        return new AutorizacaoConsultaAuditoriaTenant.Escopo(ator, tenant, Trilha.MANUTENCAO,
                Finalidade.AUDITORIA, inicio, inicio.plusSeconds(60),
                java.util.Set.of(AutorizacaoConsultaAuditoriaTenant.Campo.RESULTADO), validade);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_AUDITORIA_PRESERVACAO_CONCORRENTE", matches = "true")
    void apenasUmaLiberacaoEmDisputaPreservaAOutraOrdem() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        long outro = numero("OUTRO_TENANT");
        long autor = numero("ATOR_ABERTURA");
        long liberador = numero("ATOR_LIBERACAO");
        assertNotEquals(autor, liberador);
        var abertura = UUID.randomUUID();
        var outraOrdem = UUID.randomUUID();
        var referencia = UUID.randomUUID();
        var trilha = Trilha.MANUTENCAO;
        assertTrue(comOperador(autor, RegistroPreservacaoAuditoriaTenant.ABRIR, () ->
                preservacao.abrir(abertura, tenant, trilha,
                        RegistroPreservacaoAuditoriaTenant.Motivo.AUDITORIA, referencia)
                && preservacao.abrir(abertura, tenant, trilha,
                        RegistroPreservacaoAuditoriaTenant.Motivo.AUDITORIA, referencia)
                && preservacao.abrir(outraOrdem, tenant, trilha,
                        RegistroPreservacaoAuditoriaTenant.Motivo.INCIDENTE, referencia)));
        assertFalse(comOperador(liberador, RegistroPreservacaoAuditoriaTenant.LIBERAR, () ->
                preservacao.liberar(UUID.randomUUID(), outro, trilha, abertura, referencia)));

        var inicio = new java.util.concurrent.CountDownLatch(2);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Boolean> liberar = () -> comOperador(liberador,
                    RegistroPreservacaoAuditoriaTenant.LIBERAR, () -> {
                        inicio.countDown();
                        assertTrue(inicio.await(5, java.util.concurrent.TimeUnit.SECONDS));
                        return preservacao.liberar(UUID.randomUUID(), tenant, trilha, abertura, referencia);
                    });
            var primeira = executor.submit(liberar);
            var segunda = executor.submit(liberar);
            assertNotEquals(primeira.get(15, java.util.concurrent.TimeUnit.SECONDS),
                    segunda.get(15, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
        assertEquals(PoliticaRetencaoAuditoriaTenant.Preservacao.ATIVA,
                comOperador(autor, RegistroPreservacaoAuditoriaTenant.ABRIR,
                        () -> preservacao.consultarContencaoLocal(tenant, trilha)));
    }

    private <T> T comOperador(long ator, String autoridade, java.util.concurrent.Callable<T> acao) throws Exception {
        var requisicao = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(requisicao);
        var contexto = org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
        var usuario = org.mockito.Mockito.mock(com.empresa.erp.domain.usuario.model.UsuarioModel.class);
        org.mockito.Mockito.when(usuario.getId()).thenReturn(ator);
        org.mockito.Mockito.when(usuario.getStatus()).thenReturn(com.empresa.erp.domain.base.model.StatusEnum.ATIVO);
        var principal = new com.empresa.erp.core.security.model.UsuarioAutenticado(usuario,
                java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority(autoridade)));
        contexto.setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken
                .authenticated(principal, null, principal.getAuthorities()));
        org.springframework.security.core.context.SecurityContextHolder.setContext(contexto);
        try {
            origem.definirPlataforma();
            return acao.call();
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
            requisicao.requestCompleted();
        }
    }

    private static Evento evento(UUID correlacao, long ator, long tenant, Resultado resultado, UUID concessao) {
        var inicio = Instant.parse("2026-01-01T00:00:00Z");
        return new Evento(UUID.randomUUID(), correlacao, ator, tenant, Trilha.MANUTENCAO,
                Finalidade.AUDITORIA, inicio, inicio.plusSeconds(60), 4, 10, resultado, concessao);
    }

    private static long numero(String nome) {
        return Long.parseLong(OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_AUDITORIA_CONSULTA_" + nome));
    }
}
