package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant;
import com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant.Tipo;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.tenant.isolado.execucao-autorizada=false")
@Import(GuardaAdministrativaTenant.class)
@EnabledIfEnvironmentVariable(named = "DPT_IT_GUARDA_MANUTENCAO", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class GuardaAdministrativaTenantMySqlIntegrationTest {

    @Autowired private Environment ambiente;
    @Autowired private GuardaAdministrativaTenant guarda;
    @jakarta.persistence.PersistenceContext(unitName = "plataforma")
    private jakarta.persistence.EntityManager central;
    @Autowired @Qualifier("plataformaTransactionManager") private PlatformTransactionManager plataforma;

    @Autowired
    private com.empresa.erp.domain.plataforma.tenant.service.AdocaoGuardaTenantService adocao;

    @Autowired
    private com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia origem;

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_GUARDA_ADOCAO_ROLLBACK", matches = "true")
    void duplicataDeAuditoriaReverteAdocaoAutorizada() {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        long operacao = numero("OPERACAO");
        long ator = numero("ATOR");
        var atributos = new org.springframework.web.context.request.ServletRequestAttributes(
                new org.springframework.mock.web.MockHttpServletRequest());
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(atributos);
        var usuario = org.mockito.Mockito.mock(com.empresa.erp.domain.usuario.model.UsuarioModel.class);
        org.mockito.Mockito.when(usuario.getId()).thenReturn(ator);
        org.mockito.Mockito.when(usuario.getStatus()).thenReturn(com.empresa.erp.domain.base.model.StatusEnum.ATIVO);
        var permissao = new org.springframework.security.core.authority.SimpleGrantedAuthority(
                com.empresa.erp.domain.plataforma.tenant.service.CatalogoManutencaoTenant.AUTORIDADE);
        var principal = new com.empresa.erp.core.security.model.UsuarioAutenticado(usuario, java.util.List.of(permissao));
        var seguranca = org.springframework.security.core.context.SecurityContextHolder.getContext();
        seguranca.setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken
                .authenticated(principal, null, principal.getAuthorities()));
        try {
            origem.definirPlataforma();
            var transacao = new TransactionTemplate(plataforma);
            transacao.setTimeout(5);
            var falha = assertThrows(RuntimeException.class, () -> transacao.executeWithoutResult(status -> {
                assertTrue(guarda.bloquearTenant(tenant) && guarda.livre(tenant));
                central.createNativeQuery("""
                        INSERT INTO tenant_guarda_adocao (tenant_id, tipo, titular, ator_id, evidencia_sha256)
                        VALUES (:tenant, 'MANUTENCAO', :operacao, :ator, :evidencia)
                        """).setParameter("tenant", tenant).setParameter("operacao", operacao)
                        .setParameter("ator", ator).setParameter("evidencia", new byte[32]).executeUpdate();
                adocao.adotar(tenant, com.empresa.erp.domain.plataforma.tenant.service.AdocaoGuardaTenantService.Tipo.MANUTENCAO,
                        operacao, "a".repeat(64));
            }));
            assertTrue(java.util.stream.Stream.iterate((Throwable) falha, java.util.Objects::nonNull, Throwable::getCause)
                    .anyMatch(causa -> causa instanceof java.sql.SQLException sql && sql.getErrorCode() == 1062),
                    "O fluxo autorizado deve chegar à colisão de auditoria.");
            assertTrue(Boolean.TRUE.equals(transacao.execute(status -> {
                if (!guarda.bloquearTenant(tenant) || !guarda.livre(tenant)) {
                    return false;
                }
                var artificiais = (Number) central.createNativeQuery("""
                        SELECT COUNT(*) FROM tenant_guarda_adocao
                        WHERE tenant_id = :tenant AND tipo = 'MANUTENCAO' AND titular = :operacao
                          AND evidencia_sha256 = :evidencia
                        """).setParameter("tenant", tenant).setParameter("operacao", operacao)
                        .setParameter("evidencia", new byte[32]).getSingleResult();
                return artificiais.longValue() == 0;
            })));
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
            org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
            atributos.requestCompleted();
        }
    }

    @Test
    void falhaRealDaRestricaoDeAuditoriaReverteReserva() {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        long operacao = numero("OPERACAO");
        var transacao = new TransactionTemplate(plataforma);
        transacao.setTimeout(5);
        var falha = assertThrows(RuntimeException.class, () -> transacao.executeWithoutResult(status -> {
            assertTrue(guarda.bloquearTenant(tenant) && guarda.livre(tenant));
            guarda.reservar(tenant, Tipo.MANUTENCAO, operacao);
            central.createNativeQuery("""
                    INSERT INTO tenant_guarda_adocao (tenant_id, tipo, titular, ator_id, evidencia_sha256)
                    VALUES (:tenant, 'MANUTENCAO', :operacao, :ator, :evidencia)
                    """).setParameter("tenant", tenant).setParameter("operacao", operacao)
                    .setParameter("ator", Long.MIN_VALUE).setParameter("evidencia", new byte[32]).executeUpdate();
        }));
        assertTrue(java.util.stream.Stream.iterate((Throwable) falha, java.util.Objects::nonNull, Throwable::getCause)
                .anyMatch(causa -> causa instanceof java.sql.SQLException sql && sql.getErrorCode() == 1452),
                "A falha deve ser a chave estrangeira da auditoria.");
        assertTrue(Boolean.TRUE.equals(transacao.execute(status -> guarda.bloquearTenant(tenant) && guarda.livre(tenant))));
    }

    @Test
    void falhaDepoisDaReservaReverteGuardaEDuplicataNaoTrocaTitular() {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        long operacao = numero("OPERACAO");
        var transacao = new TransactionTemplate(plataforma);
        transacao.setTimeout(5);
        assertThrows(FalhaSintetica.class, () -> transacao.executeWithoutResult(status -> {
            assertTrue(guarda.bloquearTenant(tenant) && guarda.livre(tenant));
            guarda.reservar(tenant, Tipo.MANUTENCAO, operacao);
            assertTrue(guarda.corresponde(tenant, Tipo.MANUTENCAO, operacao));
            throw new FalhaSintetica();
        }));
        assertTrue(Boolean.TRUE.equals(transacao.execute(status -> guarda.bloquearTenant(tenant) && guarda.livre(tenant))));

        var duplicata = assertThrows(RuntimeException.class,
                () -> transacao.executeWithoutResult(status -> {
                    assertTrue(guarda.bloquearTenant(tenant));
                    guarda.reservar(tenant, Tipo.MANUTENCAO, operacao);
                    guarda.reservar(tenant, Tipo.MANUTENCAO, operacao);
                }));
        assertTrue(java.util.stream.Stream.iterate((Throwable) duplicata, java.util.Objects::nonNull, Throwable::getCause)
                .anyMatch(causa -> causa instanceof java.sql.SQLException sql && "23000".equals(sql.getSQLState())),
                "A segunda reserva deve falhar por integridade referencial ou unicidade.");
        assertTrue(Boolean.TRUE.equals(transacao.execute(status -> guarda.bloquearTenant(tenant) && guarda.livre(tenant))));
    }

    @Test
    void segundaTransacaoSoAdquireAposRollbackDaPrimeira() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        long operacao = numero("OPERACAO");
        var transacao = new TransactionTemplate(plataforma);
        transacao.setTimeout(12);
        var reservada = new java.util.concurrent.CountDownLatch(1);
        var concorrenteIniciada = new java.util.concurrent.CountDownLatch(1);
        var liberar = new java.util.concurrent.CountDownLatch(1);
        var executores = java.util.concurrent.Executors.newFixedThreadPool(2);
        var segundos = java.util.concurrent.TimeUnit.SECONDS;
        try {
            var primeira = executores.submit(() -> transacao.executeWithoutResult(status -> {
                assertTrue(guarda.bloquearTenant(tenant) && guarda.livre(tenant));
                guarda.reservar(tenant, Tipo.MANUTENCAO, operacao);
                status.setRollbackOnly();
                reservada.countDown();
                aguardar(liberar);
            }));
            aguardar(reservada);
            var segunda = executores.submit(() -> transacao.executeWithoutResult(status -> {
                status.setRollbackOnly();
                concorrenteIniciada.countDown();
                assertTrue(guarda.bloquearTenant(tenant) && guarda.livre(tenant));
                guarda.reservar(tenant, Tipo.MANUTENCAO, operacao);
                assertTrue(guarda.corresponde(tenant, Tipo.MANUTENCAO, operacao));
            }));
            aguardar(concorrenteIniciada);
            assertThrows(java.util.concurrent.TimeoutException.class,
                    () -> segunda.get(250, java.util.concurrent.TimeUnit.MILLISECONDS));
            liberar.countDown();
            primeira.get(12, segundos);
            segunda.get(12, segundos);
        } finally {
            liberar.countDown();
            executores.shutdownNow();
            assertTrue(executores.awaitTermination(15, segundos));
        }
    }

    private static void aguardar(java.util.concurrent.CountDownLatch sinal) {
        try {
            assertTrue(sinal.await(8, java.util.concurrent.TimeUnit.SECONDS));
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Ensaio interrompido.");
        }
    }

    private static long numero(String campo) {
        String valor = OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_GUARDA_MANUTENCAO_" + campo);
        assertTrue(valor.matches("[1-9][0-9]{0,17}"));
        return Long.parseLong(valor);
    }

    private static final class FalhaSintetica extends RuntimeException {
    }
}
