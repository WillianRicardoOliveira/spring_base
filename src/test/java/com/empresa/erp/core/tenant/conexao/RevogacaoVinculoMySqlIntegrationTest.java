package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.ReconciliacaoProvisionamentoTenantService;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.service.RevogacaoVinculoOrganizacionalService;
import com.empresa.erp.domain.usuario.service.UsuarioService;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@EnabledIfEnvironmentVariable(named = "DPT_IT_VINCULO_REVOGACAO", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class RevogacaoVinculoMySqlIntegrationTest {
    private static final String PREFIXO = "DPT_IT_VINCULO_";

    @Autowired private Environment ambiente;
    @Autowired private ContextoOrigemPersistencia origem;
    @Autowired private ContextoTenant tenant;
    @Autowired private ContextoOrganizacao organizacao;
    @Autowired private RevogacaoVinculoOrganizacionalService revogacao;
    @MockitoSpyBean private UsuarioService usuarios;
    @jakarta.persistence.PersistenceContext(unitName = "tenant")
    private jakarta.persistence.EntityManager empresarial;
    @MockitoSpyBean private DiarioRevogacaoTenant diario;

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_VINCULO_INTENCAO_OBSOLETA", matches = "true")
    void intencaoPreparadaAntesDaReativacaoNaoAlteraNovaRevisao() throws Exception {
        conferirDestino();
        long usuario = numero("USUARIO");
        var antes = vinculo(numero("ORGANIZACAO"));
        var original = new AtomicReference<Evento>();
        doAnswer(invocacao -> {
            Evento evento = invocacao.getArgument(0);
            Object resultado = invocacao.callRealMethod();
            if (original.compareAndSet(null, evento)) {
                revogacao.revogar(usuario);
                usuarios.reativar(usuario);
            }
            return resultado;
        }).when(diario).registrar(any(), any());

        requisicao(false, () -> assertThrows(ValidacaoException.class, () -> revogacao.revogar(usuario)));

        var depois = vinculo(numero("ORGANIZACAO"));
        assertEquals(antes.revisao() + 2, depois.revisao());
        assertEquals(StatusEnum.ATIVO.ordinal(), depois.status());
        assertEquals(antes.revisao(), original.get().revisao());
        assertEquals("CONFIRMADA", checkpoint(original.get()).estado());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_VINCULO_PERDER_CHECKPOINT", matches = "true")
    void commitEmpresarialSobreviveAInterrupcaoEConfirmaSemNovaRevogacao() throws Exception {
        conferirDestino();
        long usuario = numero("USUARIO");
        long organizacaoAlvo = numero("ORGANIZACAO");
        long outraOrganizacao = numero("OUTRA_ORGANIZACAO");
        assertNotEquals(organizacaoAlvo, outraOrganizacao);
        var outroAcesso = vinculo(outraOrganizacao);
        assertEquals(StatusEnum.ATIVO.ordinal(), outroAcesso.status());
        var antes = vinculo(organizacaoAlvo);
        var interrompido = new AtomicReference<Evento>();
        doAnswer(invocacao -> {
            interrompido.set(invocacao.getArgument(0));
            throw new IllegalStateException("Interrupcao de checkpoint da fixture.");
        }).when(diario).confirmar(any(), any(), any());

        requisicao(false, () -> {
            var falha = assertThrows(IllegalStateException.class, () -> revogacao.revogar(usuario));
            assertEquals("Interrupcao de checkpoint da fixture.", falha.getMessage());
        });
        doCallRealMethod().when(diario).confirmar(any(), any(), any());
        var evento = interrompido.get();
        var depois = vinculo(organizacaoAlvo);
        assertEquals(StatusEnum.INATIVO.ordinal(), depois.status());
        assertEquals(antes.revisao() + 1, depois.revisao());
        assertEquals("INTENCAO", checkpoint(evento).estado());
        String comprovante = comprovante(evento);

        requisicao(true, () -> {
            assertTrue(revogacao.recuperar(evento.tenant(), evento.id()));
            assertTrue(revogacao.recuperar(evento.tenant(), evento.id()));
        });

        assertEquals(new Checkpoint("CONFIRMADA", comprovante), checkpoint(evento));
        assertEquals(comprovante, comprovante(evento));
        assertEquals(depois, vinculo(organizacaoAlvo));
        assertEquals(outroAcesso, vinculo(outraOrganizacao));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_VINCULO_CONCORRENCIA", matches = "true")
    void duasExecucoesDaMesmaIntencaoGravamUmUnicoEfeito() throws Exception {
        conferirDestino();
        long usuario = numero("USUARIO");
        var antes = vinculo(numero("ORGANIZACAO"));
        var resultados = concorrer(usuario, usuario);
        assertEquals(List.of("CONFIRMADA", "CONFIRMADA"), resultados);
        assertEquals(new Vinculo(antes.revisao() + 1, StatusEnum.INATIVO.ordinal()), vinculo(numero("ORGANIZACAO")));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_VINCULO_ULTIMO_ADMIN", matches = "true")
    void revogacoesConcorrentesPreservamUltimoAdministrador() throws Exception {
        conferirDestino();
        long primeiro = numero("USUARIO");
        long segundo = numero("OUTRO_ADMIN");
        assertNotEquals(primeiro, segundo);
        long alvo = numero("ORGANIZACAO");
        var a = vinculo(primeiro, alvo);
        var b = vinculo(segundo, alvo);
        assertEquals(StatusEnum.ATIVO.ordinal(), a.status());
        assertEquals(StatusEnum.ATIVO.ordinal(), b.status());

        var resultados = concorrer(primeiro, segundo);
        assertEquals(1, resultados.stream().filter("CONFIRMADA"::equals).count());
        assertTrue(resultados.contains("O ultimo administrador ativo da organizacao nao pode ser removido."));
        var depoisA = vinculo(primeiro, alvo);
        var depoisB = vinculo(segundo, alvo);
        assertEquals(1, List.of(depoisA, depoisB).stream().filter(v -> v.status() == StatusEnum.ATIVO.ordinal()).count());
        assertEquals(1, (depoisA.revisao() - a.revisao()) + (depoisB.revisao() - b.revisao()));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_VINCULO_DOIS_OPERADORES", matches = "true")
    void intencoesDistintasDaMesmaRevisaoConfirmamSomenteUmEfeito() throws Exception {
        conferirDestino();
        long usuario = numero("USUARIO");
        long alvo = numero("ORGANIZACAO");
        long primeiro = numero("ATOR_TENANT");
        long segundo = numero("SEGUNDO_ATOR_TENANT");
        assertNotEquals(primeiro, segundo);
        var antes = vinculo(alvo);
        var eventos = new java.util.concurrent.ConcurrentLinkedQueue<Evento>();
        var resultados = concorrer(usuario, usuario, primeiro, segundo, eventos);
        assertEquals(1, resultados.stream().filter("CONFIRMADA"::equals).count());
        assertEquals(2, eventos.size());
        assertEquals(2, eventos.stream().map(Evento::id).distinct().count());
        assertTrue(eventos.stream().allMatch(evento -> evento.revisao() == antes.revisao()));
        int confirmados = 0;
        for (Evento evento : eventos) {
            if ("CONFIRMADA".equals(checkpoint(evento).estado())) {
                confirmados++;
                assertEquals(comprovante(evento), checkpoint(evento).digest());
            } else {
                assertEquals("INTENCAO", checkpoint(evento).estado());
            }
        }
        assertEquals(1, confirmados);
        assertEquals(new Vinculo(antes.revisao() + 1, StatusEnum.INATIVO.ordinal()), vinculo(alvo));
    }

    private List<String> concorrer(long primeiro, long segundo) throws Exception {
        long ator = numero("ATOR_TENANT");
        return concorrer(primeiro, segundo, ator, ator, new java.util.concurrent.ConcurrentLinkedQueue<>());
    }

    private List<String> concorrer(long primeiro, long segundo, long atorA, long atorB,
            java.util.Queue<Evento> eventos) throws Exception {
        var barreira = new java.util.concurrent.CyclicBarrier(2);
        doAnswer(invocacao -> {
            Object resultado = invocacao.callRealMethod();
            eventos.add(invocacao.getArgument(0));
            barreira.await(12, java.util.concurrent.TimeUnit.SECONDS);
            return resultado;
        }).when(diario).registrar(any(), any());
        var executores = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a = executores.submit(() -> tentarRevogar(primeiro, atorA));
            var b = executores.submit(() -> tentarRevogar(segundo, atorB));
            return List.of(a.get(30, java.util.concurrent.TimeUnit.SECONDS),
                    b.get(30, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            executores.shutdownNow();
            assertTrue(executores.awaitTermination(15, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    private String tentarRevogar(long usuario, long ator) {
        try {
            requisicao(false, ator, () -> revogacao.revogar(usuario));
            return "CONFIRMADA";
        } catch (ValidacaoException falha) {
            return falha.getMessage();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_VINCULO_MARCADOR_NEGATIVO", matches = "true")
    void marcadorCometidoAntesDaMutacaoBloqueiaAExecucaoOriginalESeuRetry() throws Exception {
        conferirDestino();
        long usuario = numero("USUARIO");
        long org = numero("ORGANIZACAO");
        var antes = vinculo(org);
        var original = new AtomicReference<Evento>();
        var digest = new AtomicReference<String>();
        doAnswer(invocacao -> {
            Evento evento = invocacao.getArgument(0);
            Object resultado = invocacao.callRealMethod();
            if (original.compareAndSet(null, evento)) {
                digest.set(revogacao.marcarNaoExecutada(evento));
                assertEquals(digest.get(), revogacao.marcarNaoExecutada(evento));
            }
            return resultado;
        }).when(diario).registrar(any(), any());

        requisicao(false, () -> {
            assertThrows(ValidacaoException.class, () -> revogacao.revogar(usuario));
            assertThrows(ValidacaoException.class, () -> revogacao.revogar(usuario));
        });

        assertEquals(antes, vinculo(org));
        assertEquals("INTENCAO", checkpoint(original.get()).estado());
        conferirMarcadorNegativo(original.get(), digest.get());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_VINCULO_PERDER_CHECKPOINT_NEGATIVO", matches = "true")
    void interrupcaoAposCommitNegativoPreservaMarcadorOriginalNoRetry() throws Exception {
        conferirDestino();
        long usuario = numero("USUARIO");
        long org = numero("ORGANIZACAO");
        var antes = vinculo(org);
        var original = new AtomicReference<Evento>();
        var digest = new AtomicReference<String>();
        var interrupcao = new IllegalStateException("Interrupcao controlada apos o commit empresarial.");
        doAnswer(invocacao -> {
            Evento evento = invocacao.getArgument(0);
            Object resultado = invocacao.callRealMethod();
            if (original.compareAndSet(null, evento)) {
                digest.set(revogacao.marcarNaoExecutada(evento));
                throw interrupcao;
            }
            return resultado;
        }).when(diario).registrar(any(), any());

        requisicao(false, () -> {
            assertEquals(interrupcao, assertThrows(IllegalStateException.class, () -> revogacao.revogar(usuario)));
            assertEquals(digest.get(), revogacao.marcarNaoExecutada(original.get()));
            assertThrows(ValidacaoException.class, () -> revogacao.revogar(usuario));
        });

        assertEquals(antes, vinculo(org));
        assertEquals("INTENCAO", checkpoint(original.get()).estado());
        conferirMarcadorNegativo(original.get(), digest.get());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_VINCULO_ROLLBACK_APOS_MUTACAO", matches = "true")
    void interrupcaoAposFlushPreservaEstadoERevisao() throws Exception {
        conferirDestino();
        long usuario = numero("USUARIO");
        long org = numero("ORGANIZACAO");
        var antes = vinculo(org);
        var original = new AtomicReference<Evento>();
        var interrupcao = new IllegalStateException("Interrupcao controlada apos a mutacao empresarial.");
        doAnswer(invocacao -> {
            Evento evento = invocacao.getArgument(0);
            Object resultado = invocacao.callRealMethod();
            original.set(evento);
            return resultado;
        }).when(diario).registrar(any(), any());
        doAnswer(invocacao -> {
            invocacao.callRealMethod();
            empresarial.flush();
            var revisao = (Number) empresarial.createNativeQuery("""
                    SELECT revisao_seguranca FROM usuario_organizacao
                    WHERE id_usuario = :usuario AND id_organizacao = :organizacao
                    """).setParameter("usuario", usuario).setParameter("organizacao", org).getSingleResult();
            assertEquals(antes.revisao() + 1, revisao.longValue());
            throw interrupcao;
        }).when(usuarios).excluir(usuario);

        requisicao(false, () -> assertEquals(interrupcao,
                assertThrows(IllegalStateException.class, () -> revogacao.revogar(usuario))));
        assertEquals(antes, vinculo(org));
        assertEquals("INTENCAO", checkpoint(original.get()).estado());
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement("""
                SELECT COUNT(*) FROM tenant_recibo_alteracao_seguranca WHERE evento_id = ? AND tenant_id = ?
                """)) {
            consulta.setBytes(1, bytes(original.get()));
            consulta.setLong(2, original.get().tenant());
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(0, linhas.getInt(1));
            }
        }
    }

    private void conferirMarcadorNegativo(Evento evento, String digest) throws Exception {
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement("""
                SELECT resultado, HEX(recibo_sha256) FROM tenant_recibo_alteracao_seguranca
                WHERE tenant_id = ? AND evento_id = ?
                """)) {
            consulta.setLong(1, evento.tenant());
            consulta.setBytes(2, bytes(evento));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals("NAO_EXECUTADA", linhas.getString(1));
                assertEquals(digest.toUpperCase(java.util.Locale.ROOT), linhas.getString(2));
                assertFalse(linhas.next());
            }
        }
    }

    private void conferirDestino() throws Exception {
        long modos = List.of("INTENCAO_OBSOLETA", "PERDER_CHECKPOINT", "CONCORRENCIA", "ULTIMO_ADMIN", "DOIS_OPERADORES", "MARCADOR_NEGATIVO", "PERDER_CHECKPOINT_NEGATIVO", "ROLLBACK_APOS_MUTACAO").stream()
                .filter(modo -> "true".equals(System.getenv(PREFIXO + modo))).count();
        assertEquals(1, modos, "Execute um unico cenario mutante por fixture.");
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        try (var conexao = central();
                var consulta = conexao.prepareStatement("""
                        SELECT l.nome_banco FROM tenant t JOIN localizacao_banco_tenant l
                          ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id WHERE t.id = ?
                        """)) {
            consulta.setLong(1, numero("TENANT"));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(OnboardingMySqlIsoladoFixture.ambiente(PREFIXO + "EMPRESA_SCHEMA"), linhas.getString(1));
                assertFalse(linhas.next());
            }
        }
    }

    private void requisicao(boolean central, Runnable acao) {
        requisicao(central, numero(central ? "ATOR_CENTRAL" : "ATOR_TENANT"), acao);
    }

    private void requisicao(boolean central, long ator, Runnable acao) {
        var atributos = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(atributos);
        var modelo = org.mockito.Mockito.mock(UsuarioModel.class);
        org.mockito.Mockito.when(modelo.getId()).thenReturn(ator);
        org.mockito.Mockito.when(modelo.getStatus()).thenReturn(StatusEnum.ATIVO);
        var principal = new UsuarioAutenticado(modelo, List.of(new SimpleGrantedAuthority(central
                ? ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO : "ACESSO_USUARIO_EXCLUIR")));
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()));
        try {
            if (central) {
                origem.definirPlataforma();
            } else {
                tenant.definir(numero("TENANT"));
                origem.definirTenant();
                organizacao.definir(numero("ORGANIZACAO"));
            }
            acao.run();
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
            atributos.requestCompleted();
        }
    }

    private static Vinculo vinculo(long organizacao) throws Exception {
        return vinculo(numero("USUARIO"), organizacao);
    }

    private static Vinculo vinculo(long usuario, long organizacao) throws Exception {
        try (var conexao = empresarial();
                var consulta = conexao.prepareStatement("""
                        SELECT revisao_seguranca, status FROM usuario_organizacao WHERE id_usuario = ? AND id_organizacao = ?
                        """)) {
            consulta.setLong(1, usuario);
            consulta.setLong(2, organizacao);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next(), "Vinculo da fixture ausente.");
                return new Vinculo(linhas.getLong(1), linhas.getInt(2));
            }
        }
    }

    private static Checkpoint checkpoint(Evento evento) throws Exception {
        try (var conexao = central(); var consulta = conexao.prepareStatement("""
                SELECT estado, HEX(recibo_sha256) FROM tenant_revogacao_seguranca WHERE tenant_id = ? AND evento_id = ?
                """)) {
            consulta.setLong(1, evento.tenant());
            consulta.setBytes(2, bytes(evento));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next(), "Intencao da fixture ausente.");
                return new Checkpoint(linhas.getString(1), linhas.getString(2));
            }
        }
    }

    private static String comprovante(Evento evento) throws Exception {
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement("""
                SELECT HEX(recibo_sha256) FROM tenant_recibo_alteracao_seguranca
                WHERE tenant_id = ? AND evento_id = ? AND tipo = 'VINCULO_ORGANIZACIONAL'
                """)) {
            consulta.setLong(1, evento.tenant());
            consulta.setBytes(2, bytes(evento));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next(), "Comprovante empresarial ausente.");
                String digest = linhas.getString(1);
                assertFalse(linhas.next());
                return digest;
            }
        }
    }

    private static java.sql.Connection central() throws Exception {
        return OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA", "erpdptcentralfixture[a-z0-9_]{1,37}", true);
    }

    private static java.sql.Connection empresarial() throws Exception {
        return OnboardingMySqlIsoladoFixture.conectar(PREFIXO + "EMPRESA", "erpdpttenant[a-z0-9_]{1,45}", true);
    }

    private static byte[] bytes(Evento evento) {
        return ByteBuffer.allocate(16).putLong(evento.id().getMostSignificantBits())
                .putLong(evento.id().getLeastSignificantBits()).array();
    }

    private static long numero(String sufixo) {
        long valor = Long.parseLong(OnboardingMySqlIsoladoFixture.ambiente(PREFIXO + sufixo));
        assertTrue(valor > 0);
        return valor;
    }

    private record Vinculo(long revisao, int status) {
    }

    private record Checkpoint(String estado, String digest) {
    }
}
