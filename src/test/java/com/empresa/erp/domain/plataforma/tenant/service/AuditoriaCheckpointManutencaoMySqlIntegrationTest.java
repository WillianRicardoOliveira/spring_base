package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.SQLException;
import java.util.Arrays;

import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.conexao.OnboardingMySqlIsoladoFixture;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Chave;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Posse;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

@SpringBootTest(classes = {ApplicationDptIsolado.class, AuditoriaCheckpointManutencaoMySqlIntegrationTest.Recibos.class}, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.tenant.isolado.execucao-autorizada=false")
@EnabledIfEnvironmentVariable(named = "DPT_IT_AUDITORIA_CHECKPOINT", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class AuditoriaCheckpointManutencaoMySqlIntegrationTest {
    @Autowired private Environment ambiente;
    @Autowired private PosseManutencaoTenantRepository repositorio;
    @Autowired private ContextoOrigemPersistencia origem;
    @Autowired @Qualifier("plataformaTransactionManager") private PlatformTransactionManager plataforma;
    @PersistenceContext(unitName = "plataforma") private EntityManager central;

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class Recibos {
        @org.springframework.context.annotation.Bean
        PosseManutencaoTenantRepository.VerificadorRecibo verificadorRecibo(Environment ambiente) throws Exception {
            return OnboardingMySqlIsoladoFixture.verificadorReciboEvolucao(ambiente);
        }
    }

    @Test
    void colisaoNaAuditoriaReverteCheckpointEPermiteConfirmarOReciboOriginal() {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        var chave = new Chave(numero("TENANT"), numero("OPERACAO"), numero("REVISAO"));
        var executor = UUID.fromString(entrada("EXECUTOR"));
        var despacho = UUID.fromString(entrada("DESPACHO"));
        var posse = new Posse(chave, executor, numero("GERACAO"), "APLICACAO");
        var intencao = new IntencaoObservada(chave, despacho, posse.geracao(), chave.revisao(),
                posse.etapa(), entrada("DIGEST_REQUISICAO"), entrada("ATESTADO_DESTINO"));
        String recibo = entrada("RECIBO");
        long ator = numero("ATOR");

        var requisicao = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(requisicao);
        var usuario = org.mockito.Mockito.mock(UsuarioModel.class);
        org.mockito.Mockito.when(usuario.getId()).thenReturn(ator);
        org.mockito.Mockito.when(usuario.getStatus()).thenReturn(StatusEnum.ATIVO);
        var principal = new UsuarioAutenticado(usuario,
                List.of(new SimpleGrantedAuthority(CatalogoManutencaoTenant.AUTORIDADE)));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        try {
            origem.definirPlataforma();
            var tx = new TransactionTemplate(plataforma);
            tx.setTimeout(5);
            assertTrue(repositorio.autenticarRecibo(intencao, recibo), "Recibo autenticado obrigatorio na fixture.");
            var antes = tx.execute(status -> retrato(chave));
            assertEquals("INTENCAO", antes.get(6));
            assertNull(antes.get(7));
            assertEquals(0L, ((Number) antes.get(8)).longValue());

            var falha = assertThrows(RuntimeException.class, () -> tx.executeWithoutResult(status -> {
                assertEquals(1, central.createNativeQuery("""
                        INSERT INTO tenant_manutencao_evento
                            (operacao_id, revisao_operacao, geracao_posse, ator_id, evento, etapa)
                        VALUES (:operacao, :revisao, :geracao, :ator, 'INTENCAO_EXTERNA', 'APLICACAO')
                        """).setParameter("operacao", chave.operacao()).setParameter("revisao", chave.revisao() + 1)
                        .setParameter("geracao", posse.geracao()).setParameter("ator", ator).executeUpdate());
                repositorio.confirmarEfeito(posse, despacho, recibo);
            }));
            assertTrue(java.util.stream.Stream.iterate((Throwable) falha, java.util.Objects::nonNull, Throwable::getCause)
                    .anyMatch(causa -> causa instanceof SQLException sql && sql.getErrorCode() == 1062));
            assertEquals(antes, tx.execute(status -> retrato(chave)));

            tx.executeWithoutResult(status -> {
                assertTrue(repositorio.confirmarEfeito(posse, despacho, recibo));
                assertFalse(repositorio.confirmarEfeito(posse, despacho, recibo));
                var confirmado = retrato(chave);
                assertEquals("VALIDACAO", confirmado.get(1));
                assertEquals(chave.revisao() + 1, ((Number) confirmado.get(2)).longValue());
                assertEquals("CONFIRMADA", confirmado.get(6));
                assertEquals(recibo, ((String) confirmado.get(7)).toLowerCase(java.util.Locale.ROOT));
                assertEquals(1L, ((Number) confirmado.get(8)).longValue());
                assertEquals("SUSPENSO", confirmado.get(9));
                assertEquals(0L, ((Number) confirmado.get(10)).longValue());
                var evento = (Object[]) central.createNativeQuery("""
                        SELECT evento, etapa, ator_id, geracao_posse, HEX(evidencia_sha256)
                        FROM tenant_manutencao_evento WHERE operacao_id = :operacao AND revisao_operacao = :revisao
                        """).setParameter("operacao", chave.operacao())
                        .setParameter("revisao", chave.revisao() + 1).getSingleResult();
                assertEquals("CHECKPOINT", evento[0]);
                assertEquals("VALIDACAO", evento[1]);
                assertEquals(ator, ((Number) evento[2]).longValue());
                assertEquals(posse.geracao(), ((Number) evento[3]).longValue());
                assertEquals(recibo, ((String) evento[4]).toLowerCase(java.util.Locale.ROOT));
                status.setRollbackOnly();
            });
            assertEquals(antes, tx.execute(status -> retrato(chave)));
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
            requisicao.requestCompleted();
        }
    }

    private List<Object> retrato(Chave chave) {
        return Arrays.asList((Object[]) central.createNativeQuery("""
                SELECT o.estado, o.etapa, o.revisao_operacao, HEX(o.executor_id), o.geracao_posse,
                       o.posse_expira_em, i.estado, HEX(i.recibo_sha256),
                       (SELECT COUNT(*) FROM tenant_manutencao_evento e
                        WHERE e.operacao_id = o.id AND e.revisao_operacao = :revisao + 1),
                       t.estado_ciclo_vida, CAST(t.acesso_habilitado AS UNSIGNED)
                FROM tenant_manutencao_operacao o JOIN tenant_manutencao_intencao i ON i.operacao_id = o.id
                JOIN tenant t ON t.id = o.tenant_id
                WHERE o.tenant_id = :tenant AND o.id = :operacao AND i.revisao_despacho = :revisao
                """).setParameter("tenant", chave.tenant()).setParameter("operacao", chave.operacao())
                .setParameter("revisao", chave.revisao()).getSingleResult());
    }

    private static long numero(String nome) {
        return Long.parseLong(entrada(nome));
    }

    private static String entrada(String nome) {
        String valor = System.getenv("DPT_IT_AUDITORIA_CHECKPOINT_" + nome);
        assertNotNull(valor, "Parametro obrigatorio: " + nome);
        assertFalse(valor.isBlank(), "Parametro obrigatorio: " + nome);
        return valor;
    }
}
