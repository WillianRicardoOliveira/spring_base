package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.plataforma.tenant.service.ReconciliacaoProvisionamentoTenantService;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@EnabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_CHECKPOINT_PERDIDO", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class LogoutCheckpointPerdidoMySqlIntegrationTest {
    private static final String PREFIXO = "DPT_IT_LOGOUT_CHECKPOINT_";

    @Autowired private Environment ambiente;
    @Autowired private ContextoOrigemPersistencia origem;
    @Autowired private com.empresa.erp.core.security.service.UsuarioAutenticadoService identidades;
    @Autowired private com.empresa.erp.core.security.service.AutoridadesOrganizacaoService autoridades;

    @org.junit.jupiter.api.BeforeEach
    void restringirModosMutantes() {
        long ativos = List.of("DPT_IT_LOGOUT_INTERROMPER_CHECKPOINT", "DPT_IT_LOGOUT_LOTE_INTERROMPER_CHECKPOINT",
                "DPT_IT_LOGOUT_LOTE_CONCORRENTE", "DPT_IT_LOGOUT_LOTE_OPERADORES_DISTINTOS",
                "DPT_IT_LOGOUT_LOTE_GERACAO_OBSOLETA").stream().filter(nome -> "true".equals(System.getenv(nome))).count();
        assertTrue(ativos <= 1, "A fixture descartável admite um único modo mutante.");
    }
    @Autowired private ConfiguracaoRecuperacaoLogoutIsolado.RecuperacaoLogout recuperacao;

    @Autowired
    private com.empresa.erp.core.tenant.contexto.ContextoTenant contextoTenant;

    @Autowired
    private com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService sessoes;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant diario;

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_INTERROMPER_CHECKPOINT", matches = "true")
    void interrompeConfirmacaoAposCommitEmpresarialERecupera() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        var evento = UUID.fromString(OnboardingMySqlIsoladoFixture.ambiente(PREFIXO + "EVENTO"));
        var atributos = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(atributos);
        try {
            contextoTenant.definir(tenant);
            origem.definirTenant();
            org.mockito.Mockito.doThrow(new IllegalStateException("Interrupcao de checkpoint da fixture."))
                    .when(diario).confirmar(org.mockito.ArgumentMatchers.argThat(e ->
                            e != null && e.tenant() == tenant && evento.equals(e.id())),
                            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
            var falha = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                    () -> sessoes.revogarSessao(OnboardingMySqlIsoladoFixture.ambiente(PREFIXO + "REFRESH_TOKEN")));
            assertEquals("Interrupcao de checkpoint da fixture.", falha.getMessage());
        } finally {
            org.mockito.Mockito.doCallRealMethod()
                    .when(diario).confirmar(org.mockito.ArgumentMatchers.argThat(e ->
                            e != null && e.tenant() == tenant && evento.equals(e.id())),
                            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
            RequestContextHolder.resetRequestAttributes();
            atributos.requestCompleted();
        }
        confirmaReciboJaPersistidoSemRepetirRevogacao();
    }

    @Test
    @org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_INTERROMPER_CHECKPOINT", matches = "true")
    @org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_LOTE_INTERROMPER_CHECKPOINT", matches = "true")
    @org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_LOTE_CONCORRENTE", matches = "true")
    @org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_LOTE_OPERADORES_DISTINTOS", matches = "true")
    @org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_LOTE_GERACAO_OBSOLETA", matches = "true")
    void confirmaReciboJaPersistidoSemRepetirRevogacao() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        confirmarReciboJaPersistido(tenant, UUID.fromString(OnboardingMySqlIsoladoFixture.ambiente(PREFIXO + "EVENTO")));
    }

    private void confirmarReciboJaPersistido(long tenant, UUID uuid) throws Exception {
        byte[] evento = bytes(uuid);
        var antes = central(tenant, evento);
        assertTrue(List.of("INTENCAO", "INDETERMINADA").contains(antes.estado()));
        var reciboAntes = empresarial(tenant, evento, antes.banco());

        var atributos = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(atributos);
        var modelo = org.mockito.Mockito.mock(UsuarioModel.class);
        org.mockito.Mockito.when(modelo.getId()).thenReturn(numero("ATOR"));
        org.mockito.Mockito.when(modelo.getStatus()).thenReturn(StatusEnum.ATIVO);
        var principal = new UsuarioAutenticado(modelo, List.of(new SimpleGrantedAuthority(
                ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO)));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        try {
            origem.definirPlataforma();
            var pagina = Map.of(tenant, antes.sequencia() - 1);
            assertTrue(recuperacao.recuperar(pagina).get(tenant).orElseThrow().confirmados() > 0);
            var confirmacao = central(tenant, evento);
            assertEquals("CONFIRMADA", confirmacao.estado());
            assertEquals(reciboAntes.digest(), confirmacao.digest());
            recuperacao.recuperar(pagina);
            assertEquals(confirmacao, central(tenant, evento));
            assertEquals(reciboAntes, empresarial(tenant, evento, antes.banco()));
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
            atributos.requestCompleted();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_LOTE_INTERROMPER_CHECKPOINT", matches = "true")
    void recuperaSegundoReciboDoLoteSemAlterarOPrimeiro() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        long usuario = numero("LOTE_USUARIO");
        long ator = numero("LOTE_ATOR");
        org.junit.jupiter.api.Assertions.assertNotEquals(usuario, ator);
        var confirmacoes = new java.util.ArrayList<UUID>();
        var interrupcao = new IllegalStateException("Interrupcao de checkpoint da fixture.");
        org.mockito.Mockito.doAnswer(invocacao -> {
            com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento evento = invocacao.getArgument(0);
            confirmacoes.add(evento.id());
            if (confirmacoes.size() == 2) {
                throw interrupcao;
            }
            return invocacao.callRealMethod();
        }).when(diario).confirmar(org.mockito.ArgumentMatchers.argThat(
                e -> e != null && e.tenant() == tenant && e.alvo() == usuario),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());

        var atributos = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(atributos);
        var modelo = org.mockito.Mockito.mock(UsuarioModel.class);
        org.mockito.Mockito.when(modelo.getId()).thenReturn(ator);
        org.mockito.Mockito.when(modelo.getStatus()).thenReturn(StatusEnum.ATIVO);
        var principal = new UsuarioAutenticado(modelo, List.of(new SimpleGrantedAuthority("ACESSO_USUARIO_EXCLUIR")));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        try {
            contextoTenant.definir(tenant);
            origem.definirTenant();
            assertEquals(interrupcao, org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                    () -> sessoes.revogarSessoesDoUsuario(usuario, ator, "REVOGACAO_EM_LOTE")));
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
            atributos.requestCompleted();
        }

        assertEquals(2, confirmacoes.size());
        byte[] primeiro = bytes(confirmacoes.get(0));
        var confirmado = central(tenant, primeiro);
        assertEquals("CONFIRMADA", confirmado.estado());
        var comprovante = empresarial(tenant, primeiro, confirmado.banco());
        confirmarReciboJaPersistido(tenant, confirmacoes.get(1));
        assertEquals(confirmado, central(tenant, primeiro));
        assertEquals(comprovante, empresarial(tenant, primeiro, confirmado.banco()));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_LOTE_CONCORRENTE", matches = "true")
    void produtoresDaMesmaIntencaoConfirmamUmUnicoRecibo() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        long usuario = numero("LOTE_USUARIO");
        long ator = numero("LOTE_ATOR");
        var primeiro = new java.util.concurrent.atomic.AtomicReference<UUID>();
        var encontro = new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(invocacao -> {
            com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento evento = invocacao.getArgument(0);
            Object resultado = invocacao.callRealMethod();
            primeiro.compareAndSet(null, evento.id());
            if (primeiro.get().equals(evento.id())) {
                encontro.await(10, java.util.concurrent.TimeUnit.SECONDS);
            }
            return resultado;
        }).when(diario).registrar(org.mockito.ArgumentMatchers.argThat(e ->
                e != null && e.tenant() == tenant && e.alvo() == usuario), org.mockito.ArgumentMatchers.any());

        try (var executor = new ExecutorDaFixture()) {
            var a = executor.pool.submit(() -> revogarLoteNaRequisicao(tenant, usuario, ator));
            var b = executor.pool.submit(() -> revogarLoteNaRequisicao(tenant, usuario, ator));
            a.get(20, java.util.concurrent.TimeUnit.SECONDS);
            b.get(20, java.util.concurrent.TimeUnit.SECONDS);
        }
        byte[] evento = bytes(primeiro.get());
        var confirmado = central(tenant, evento);
        assertEquals("CONFIRMADA", confirmado.estado());
        assertEquals(confirmado.digest(), empresarial(tenant, evento, confirmado.banco()).digest());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_LOTE_GERACAO_OBSOLETA", matches = "true")
    void rejeitaGeracaoAvancadaAposCommitDaIntencao() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        long usuario = numero("LOTE_USUARIO");
        long ator = numero("LOTE_ATOR");
        var original = new java.util.concurrent.atomic.AtomicReference<
                com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento>();
        org.mockito.Mockito.doAnswer(invocacao -> {
            com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento evento = invocacao.getArgument(0);
            Object resultado = invocacao.callRealMethod();
            if (original.compareAndSet(null, evento)) {
                var intencao = central(tenant, bytes(evento.id()));
                assertEquals("INTENCAO", intencao.estado());
                try (var conexao = OnboardingMySqlIsoladoFixture.conectar(PREFIXO + "CONTROLE_GERACAO",
                        "erpdpttenant[a-z0-9_]{1,45}", false);
                        var comando = conexao.prepareStatement("""
                                UPDATE tenant_seguranca_sessao SET geracao = geracao + 1
                                WHERE id = 1 AND tenant_id = ? AND geracao = ? AND emissao_bloqueada = FALSE
                                """)) {
                    assertEquals(intencao.banco(), conexao.getCatalog());
                    assertTrue(conexao.getAutoCommit());
                    comando.setLong(1, tenant);
                    comando.setLong(2, evento.revisao());
                    assertEquals(1, comando.executeUpdate());
                }
            }
            return resultado;
        }).when(diario).registrar(org.mockito.ArgumentMatchers.argThat(e ->
                e != null && e.tenant() == tenant && e.alvo() == usuario), org.mockito.ArgumentMatchers.any());

        var falha = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> revogarLoteComOperadorPersistido(tenant, usuario, ator, "LOTE_EMAIL_ATOR"));
        assertEquals("Revogacao de sessao requer reconciliacao.", falha.getMessage());
        var evento = original.get();
        var intencao = central(tenant, bytes(evento.id()));
        assertEquals("INTENCAO", intencao.estado());
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar(PREFIXO + "EMPRESA", "erpdpttenant[a-z0-9_]{1,45}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT s.status, s.geracao_seguranca, s.revogado_em,
                               (SELECT COUNT(*) FROM tenant_recibo_revogacao_sessao r WHERE r.evento_id = ?)
                        FROM usuario_sessao s WHERE s.id = ? AND s.id_usuario = ?
                        """)) {
            assertEquals(intencao.banco(), conexao.getCatalog());
            consulta.setBytes(1, bytes(evento.id()));
            consulta.setLong(2, evento.relacionado());
            consulta.setLong(3, usuario);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(StatusEnum.ATIVO.ordinal(), linhas.getInt(1));
                assertEquals(evento.revisao(), linhas.getLong(2));
                org.junit.jupiter.api.Assertions.assertNull(linhas.getObject(3));
                assertEquals(0, linhas.getInt(4));
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_LOGOUT_LOTE_OPERADORES_DISTINTOS", matches = "true")
    void operadoresDistintosConfirmamApenasAIntencaoComRecibo() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long tenant = numero("TENANT");
        long usuario = numero("LOTE_USUARIO");
        long atorA = numero("LOTE_ATOR");
        long atorB = numero("LOTE_ATOR_B");
        assertEquals(3, java.util.Set.of(usuario, atorA, atorB).size());
        var encontro = new java.util.concurrent.CyclicBarrier(2);
        var eventos = new java.util.concurrent.ConcurrentHashMap<Long,
                com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento>();
        org.mockito.Mockito.doAnswer(invocacao -> {
            com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento evento = invocacao.getArgument(0);
            Object resultado = invocacao.callRealMethod();
            if (eventos.putIfAbsent(evento.atorEmpresarial(), evento) == null) {
                encontro.await(10, java.util.concurrent.TimeUnit.SECONDS);
            }
            return resultado;
        }).when(diario).registrar(org.mockito.ArgumentMatchers.argThat(e ->
                e != null && e.tenant() == tenant && e.alvo() == usuario), org.mockito.ArgumentMatchers.any());
        try (var executor = new ExecutorDaFixture()) {
            var a = executor.pool.submit(() -> disputarLote(tenant, usuario, atorA, "LOTE_EMAIL_ATOR"));
            var b = executor.pool.submit(() -> disputarLote(tenant, usuario, atorB, "LOTE_EMAIL_ATOR_B"));
            assertTrue(a.get(20, java.util.concurrent.TimeUnit.SECONDS) ^ b.get(20, java.util.concurrent.TimeUnit.SECONDS));
        }
        var eventoA = eventos.get(atorA);
        var eventoB = eventos.get(atorB);
        assertEquals(eventoA.relacionado(), eventoB.relacionado());
        assertEquals(eventoA.revisao(), eventoB.revisao());
        org.junit.jupiter.api.Assertions.assertNotEquals(eventoA.id(), eventoB.id());
        var centralA = central(tenant, bytes(eventoA.id()));
        var centralB = central(tenant, bytes(eventoB.id()));
        boolean aConfirmado = "CONFIRMADA".equals(centralA.estado());
        var vencedor = aConfirmado ? eventoA : eventoB;
        var estado = aConfirmado ? centralA : centralB;
        assertEquals("INTENCAO", (aConfirmado ? centralB : centralA).estado());
        assertEquals(estado.digest(), empresarial(tenant, bytes(vencedor.id()), estado.banco()).digest());
    }

    private boolean disputarLote(long tenant, long usuario, long ator, String email) {
        try {
            revogarLoteComOperadorPersistido(tenant, usuario, ator, email);
            return true;
        } catch (IllegalStateException falha) {
            assertEquals("Revogacao de sessao requer reconciliacao.", falha.getMessage());
            return false;
        }
    }

    private void revogarLoteComOperadorPersistido(long tenant, long usuario, long ator, String email) {
        var atributos = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(atributos);
        try {
            contextoTenant.definir(tenant);
            origem.definirTenant();
            var carregado = identidades.buscarPorEmail(OnboardingMySqlIsoladoFixture.ambiente(PREFIXO + email));
            assertNotNull(carregado);
            assertEquals(ator, carregado.getId());
            var permissoes = autoridades.buscar(ator, numero("LOTE_ORGANIZACAO"));
            assertTrue(permissoes.stream().anyMatch(a -> "ACESSO_USUARIO_EXCLUIR".equals(a.getAuthority())));
            var principal = new UsuarioAutenticado(carregado.getUsuario(), permissoes);
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(principal, null, permissoes));
            sessoes.revogarSessoesDoUsuario(usuario, ator, "REVOGACAO_EM_LOTE");
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
            atributos.requestCompleted();
        }
    }

    private void revogarLoteNaRequisicao(long tenant, long usuario, long ator) {
        var atributos = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(atributos);
        var modelo = org.mockito.Mockito.mock(UsuarioModel.class);
        org.mockito.Mockito.when(modelo.getId()).thenReturn(ator);
        org.mockito.Mockito.when(modelo.getStatus()).thenReturn(StatusEnum.ATIVO);
        var principal = new UsuarioAutenticado(modelo, List.of(new SimpleGrantedAuthority("ACESSO_USUARIO_EXCLUIR")));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        try {
            contextoTenant.definir(tenant);
            origem.definirTenant();
            sessoes.revogarSessoesDoUsuario(usuario, ator, "REVOGACAO_EM_LOTE");
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
            atributos.requestCompleted();
        }
    }

    private static final class ExecutorDaFixture implements AutoCloseable {
        private final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);

        @Override
        public void close() {
            pool.shutdownNow();
        }
    }

    private static byte[] bytes(UUID uuid) {
        return ByteBuffer.allocate(16).putLong(uuid.getMostSignificantBits()).putLong(uuid.getLeastSignificantBits()).array();
    }

    private static Central central(long tenant, byte[] evento) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT r.sequencia, r.estado, HEX(r.recibo_sha256), r.confirmado_em, l.nome_banco
                        FROM tenant_revogacao_seguranca r JOIN tenant t ON t.id = r.tenant_id
                        JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                        WHERE r.tenant_id = ? AND r.evento_id = ? AND r.tipo = 'SESSAO'
                        """)) {
            consulta.setLong(1, tenant);
            consulta.setBytes(2, evento);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next(), "Intencao de logout ausente.");
                return new Central(linhas.getLong(1), linhas.getString(2), linhas.getString(3),
                        linhas.getString(4), linhas.getString(5));
            }
        }
    }

    private static Empresarial empresarial(long tenant, byte[] evento, String banco) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar(PREFIXO + "EMPRESA", "erpdpttenant[a-z0-9_]{1,45}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT r.recibo_sha256, r.revogado_em, s.revogado_em, s.status
                        FROM tenant_recibo_revogacao_sessao r JOIN usuario_sessao s
                          ON s.id = r.sessao_id AND s.id_usuario = r.usuario_id
                        WHERE r.tenant_id = ? AND r.evento_id = ?
                        """)) {
            assertEquals(banco, conexao.getCatalog(), "O recibo deve pertencer ao destino autoritativo.");
            consulta.setLong(1, tenant);
            consulta.setBytes(2, evento);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next(), "Recibo empresarial ainda nao confirmado.");
                assertEquals(StatusEnum.INATIVO.ordinal(), linhas.getInt(4));
                String revogacao = linhas.getString(3);
                assertNotNull(revogacao);
                return new Empresarial(HexFormat.of().withUpperCase().formatHex(linhas.getBytes(1)),
                        linhas.getString(2), revogacao);
            }
        }
    }

    private static long numero(String sufixo) {
        long valor = Long.parseLong(OnboardingMySqlIsoladoFixture.ambiente(PREFIXO + sufixo));
        assertTrue(valor > 0);
        return valor;
    }

    private record Central(long sequencia, String estado, String digest, String confirmadoEm, String banco) {
    }

    private record Empresarial(String digest, String reciboEm, String revogadoEm) {
    }
}
