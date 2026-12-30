package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.security.service.UsuarioAutenticadoService;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.acesso.perfil.service.RevogacaoPerfisTenantService;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

@SpringBootTest(classes = {ApplicationDptIsolado.class,
        RevogacaoPerfisCheckpointMySqlIntegrationTest.ComprovanteInterrompido.class},
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@org.junit.jupiter.api.condition.EnabledIf("fixtureHabilitada")
@org.junit.jupiter.api.Tag("integracao-externa")
class RevogacaoPerfisCheckpointMySqlIntegrationTest {
    private static final String PREFIXO = "DPT_IT_REVOGACAO_PERFIL_";

    @Autowired private Environment ambiente;
    @Autowired private ContextoOrigemPersistencia origem;
    @Autowired private ContextoTenant tenant;
    @Autowired private ContextoOrganizacao organizacao;
    @Autowired private UsuarioAutenticadoService usuarios;
    @Autowired private com.empresa.erp.domain.acesso.usuarioPerfil.repository.UsuarioPerfilRepository autoridades;
    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("tenantTransactionManager")
    private org.springframework.transaction.PlatformTransactionManager transacoesTenant;
    @Autowired private RevogacaoPerfisTenantService produtor;
    @Autowired private com.empresa.erp.domain.acesso.usuarioPerfil.controller.UsuarioPerfilController atribuicoes;
    @Autowired private com.empresa.erp.domain.acesso.perfilPermissao.controller.PerfilPermissaoController permissoes;
    @Autowired private com.empresa.erp.domain.plataforma.acesso.usuarioPerfil.repository.UsuarioPerfilPlataformaRepository autoridadesPlataforma;
    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("plataformaTransactionManager")
    private org.springframework.transaction.PlatformTransactionManager transacoesPlataforma;
    @MockitoSpyBean private DiarioRevogacaoTenant diario;

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_REVOGACAO_PERFIL_CHECKPOINT", matches = "true")
    void preservaEfeitoEComprovanteAposFalhaDaConfirmacaoCentral() throws Exception {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        long idTenant = numero("TENANT");
        long idOrganizacao = numero("ORGANIZACAO");
        long idAlvo = numero("ALVO");
        Tipo tipo = Tipo.valueOf(entrada("TIPO"));
        assertTrue(tipo == Tipo.PERFIL || tipo == Tipo.USUARIO_PERFIL || tipo == Tipo.PERFIL_PERMISSAO);
        var capturado = new AtomicReference<Evento>();
        var interrupcao = new IllegalStateException("Interrupcao controlada da confirmacao central.");
        org.mockito.Mockito.doAnswer(invocacao -> {
            capturado.set(invocacao.getArgument(0));
            throw interrupcao;
        }).when(diario).confirmar(org.mockito.ArgumentMatchers.argThat(evento -> evento != null
                && evento.tenant() == idTenant && evento.tipo() == tipo && evento.alvo() == idAlvo),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(Long.class), org.mockito.ArgumentMatchers.any());

        emRequisicao(() -> assertEquals(interrupcao, assertThrows(IllegalStateException.class,
                () -> produtor.revogar(tipo, idAlvo))));
        var evento = capturado.get();
        assertNotNull(evento);
        String banco;
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT l.nome_banco, r.estado FROM tenant_revogacao_seguranca r
                        JOIN tenant t ON t.id = r.tenant_id
                        JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                        WHERE r.tenant_id = ? AND r.evento_id = ?
                        """)) {
            consulta.setLong(1, idTenant);
            consulta.setBytes(2, bytes(evento));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                banco = linhas.getString(1);
                assertEquals("INTENCAO", linhas.getString(2));
            }
        }
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar(PREFIXO + "EMPRESA", "erpdpttenant[a-z0-9_]{1,45}", true);
                var consulta = conexao.prepareStatement("""
                        SELECT resultado, revisao_produtor, digest_intencao, autor_empresarial_id
                        FROM tenant_recibo_alteracao_seguranca
                        WHERE evento_id = ? AND tenant_id = ? AND tipo = ? AND alvo_id = ?
                        """)) {
            assertEquals(banco, conexao.getCatalog());
            consulta.setBytes(1, bytes(evento));
            consulta.setLong(2, idTenant);
            consulta.setString(3, tipo.name());
            consulta.setLong(4, idAlvo);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals("EXECUTADA", linhas.getString(1));
                assertEquals(evento.revisao(), linhas.getLong(2));
                assertEquals(evento.digest(), HexFormat.of().formatHex(linhas.getBytes(3)));
                assertEquals(evento.atorEmpresarial(), linhas.getLong(4));
                assertTrue(!linhas.next());
            }
        }

        var efetivado = estado(tipo, idAlvo);
        assertEquals(2, efetivado.status());
        assertEquals(evento.revisao() + 1, efetivado.revisao());
        emReconciliacao(() -> {
            assertTrue(produtor.recuperar(idTenant, evento.id(), tipo));
            assertTrue(produtor.recuperar(idTenant, evento.id(), tipo));
        });
        assertEquals("CONFIRMADA", estadoCentral(evento));
        conferirRevisaoResultante(evento, efetivado.revisaoPerfil());
        assertEquals(efetivado, estado(tipo, idAlvo));
        assertEquals(1, contarComprovantes(evento));
    }

    static boolean fixtureHabilitada() {
        return "true".equals(System.getenv(PREFIXO + "HABILITADA"))
                || "true".equals(System.getenv(PREFIXO + "CHECKPOINT"));
    }

    @org.junit.jupiter.api.BeforeEach
    void verificarFixture() throws Exception {
        long modos = java.util.List.of("CHECKPOINT", "CONCORRENCIA", "ROLLBACK", "REVISAO_OBSOLETA", "PROTECAO", "ISOLAMENTO", "NOVA_ATRIBUICAO", "REATIVACAO").stream()
                .filter(modo -> "true".equals(System.getenv(PREFIXO + modo))).count();
        assertEquals(1, modos, "Selecione um único modo mutante por fixture.");
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambiente);
        try (var conexao = central(); var consulta = conexao.prepareStatement("""
                SELECT l.nome_banco FROM tenant t JOIN localizacao_banco_tenant l
                  ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                WHERE t.id = ? AND t.estado_ciclo_vida = 'ATIVO' AND l.estado_localizacao = 'PRONTA'
                """)) {
            consulta.setLong(1, numero("TENANT"));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(entrada("EMPRESA_SCHEMA"), linhas.getString(1));
                assertTrue(!linhas.next());
            }
        }
    }

    private void emRequisicao(Runnable acao) {
        long idTenant = numero("TENANT");
        long idOrganizacao = numero("ORGANIZACAO");

        var requisicao = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(requisicao);
        try {
            tenant.definir(idTenant);
            origem.definirTenant();
            organizacao.definir(idOrganizacao);
            var usuario = usuarios.buscarPorEmail(entrada("EMAIL_ATOR"));
            assertNotNull(usuario);
            assertEquals(numero("ATOR"), usuario.getId());
            var leitura = new org.springframework.transaction.support.TransactionTemplate(transacoesTenant);
            leitura.setReadOnly(true);
            var chaves = leitura.execute(status -> autoridades.buscarChavesPermissoesAtivasPorUsuarioEOrganizacao(
                    usuario.getId(), idOrganizacao,
                    com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum.ORGANIZACAO,
                    com.empresa.erp.domain.base.model.StatusEnum.ATIVO).stream()
                    .map(org.springframework.security.core.authority.SimpleGrantedAuthority::new).toList());
            assertNotNull(chaves);
            var principal = new UsuarioAutenticado(usuario.getUsuario(), chaves);
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(principal, null, chaves));
            acao.run();
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
            requisicao.requestCompleted();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_REVOGACAO_PERFIL_CONCORRENCIA", matches = "true")
    void somenteUmProdutorAplicaEConfirmaAIntencao() throws Exception {
        Tipo tipo = tipo();
        long alvo = numero("ALVO");
        var antes = estado(tipo, alvo);
        var encontro = new java.util.concurrent.CyclicBarrier(2);
        var evento = new AtomicReference<Evento>();
        org.mockito.Mockito.doAnswer(chamada -> {
            Evento atual = chamada.getArgument(0);
            Object resultado = chamada.callRealMethod();
            evento.compareAndSet(null, atual);
            assertEquals(evento.get(), atual);
            encontro.await(10, java.util.concurrent.TimeUnit.SECONDS);
            return resultado;
        }).when(diario).registrar(org.mockito.ArgumentMatchers.argThat(e -> corresponde(e, tipo, alvo)),
                org.mockito.ArgumentMatchers.any());

        var threads = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var primeira = threads.submit(() -> tentar(tipo, alvo));
            var segunda = threads.submit(() -> tentar(tipo, alvo));
            assertTrue(primeira.get(20, java.util.concurrent.TimeUnit.SECONDS)
                    ^ segunda.get(20, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            threads.shutdownNow();
        }
        var depois = estado(tipo, alvo);
        assertEquals(2, depois.status());
        assertEquals(antes.revisao() + 1, depois.revisao());
        assertEquals(antes.revisaoPerfil() + 1, depois.revisaoPerfil());
        assertEquals("CONFIRMADA", estadoCentral(evento.get()));
        conferirRevisaoResultante(evento.get(), depois.revisaoPerfil());
        assertEquals(1, contarComprovantes(evento.get()));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_REVOGACAO_PERFIL_ROLLBACK", matches = "true")
    void falhaAoPrepararInsertReverteLinhaERevisaoDoPai() throws Exception {
        Tipo tipo = tipo();
        long alvo = numero("ALVO");
        var antes = estado(tipo, alvo);
        var evento = new AtomicReference<Evento>();
        org.mockito.Mockito.doAnswer(chamada -> {
            Object resultado = chamada.callRealMethod();
            evento.set(chamada.getArgument(0));
            return resultado;
        }).when(diario).registrar(org.mockito.ArgumentMatchers.argThat(e -> corresponde(e, tipo, alvo)),
                org.mockito.ArgumentMatchers.any());
        var interrupcao = new FalhaComprovante();
        ComprovanteInterrompido.FALHA.set(interrupcao);
        try {
            var falha = assertThrows(RuntimeException.class, () -> emRequisicao(() -> produtor.revogar(tipo, alvo)));
            assertTrue(java.util.stream.Stream.<Throwable>iterate(falha, java.util.Objects::nonNull, Throwable::getCause)
                    .anyMatch(causa -> causa == interrupcao));
        } finally {
            ComprovanteInterrompido.FALHA.remove();
        }
        assertEquals(antes, estado(tipo, alvo));
        assertEquals("INTENCAO", estadoCentral(evento.get()));
        assertEquals(0, contarComprovantes(evento.get()));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_REVOGACAO_PERFIL_REVISAO_OBSOLETA", matches = "true")
    void alteracaoNaAtribuicaoInvalidaIntencaoAnteriorDoPerfil() throws Exception {
        long perfil = numero("ALVO");
        long atribuicao = numero("ATRIBUICAO");
        var antes = estado(Tipo.PERFIL, perfil);
        var intencao = new AtomicReference<Evento>();
        org.mockito.Mockito.doAnswer(chamada -> {
            Object resultado = chamada.callRealMethod();
            if (intencao.compareAndSet(null, chamada.getArgument(0))) {
                produtor.revogar(Tipo.USUARIO_PERFIL, atribuicao);
            }
            return resultado;
        }).when(diario).registrar(org.mockito.ArgumentMatchers.argThat(e -> corresponde(e, Tipo.PERFIL, perfil)),
                org.mockito.ArgumentMatchers.any());

        assertThrows(com.empresa.erp.core.exception.ValidacaoException.class,
                () -> emRequisicao(() -> produtor.revogar(Tipo.PERFIL, perfil)));
        var depois = estado(Tipo.PERFIL, perfil);
        assertEquals(antes.status(), depois.status());
        assertEquals(antes.revisao() + 1, depois.revisao());
        assertEquals(2, estado(Tipo.USUARIO_PERFIL, atribuicao).status());
        assertEquals("INTENCAO", estadoCentral(intencao.get()));
        assertEquals(0, contarComprovantes(intencao.get()));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_REVOGACAO_PERFIL_PROTECAO", matches = "true")
    void preservaAlvoProtegidoESuaRevisao() throws Exception {
        Tipo tipo = tipo();
        long alvo = numero("ALVO");
        String trecho = switch (tipo) {
            case PERFIL -> "Perfil critico do sistema";
            case USUARIO_PERFIL -> "O ultimo administrador ativo da organizacao";
            case PERFIL_PERMISSAO -> "Permissoes de perfil critico do sistema";
            default -> throw new IllegalArgumentException("Alvo de protecao invalido.");
        };
        var antes = estado(tipo, alvo);
        var evento = new AtomicReference<Evento>();
        org.mockito.Mockito.doAnswer(chamada -> {
            Object resultado = chamada.callRealMethod();
            evento.set(chamada.getArgument(0));
            return resultado;
        }).when(diario).registrar(org.mockito.ArgumentMatchers.argThat(e -> corresponde(e, tipo, alvo)),
                org.mockito.ArgumentMatchers.any());
        emRequisicao(() -> {
            var falha = assertThrows(com.empresa.erp.core.exception.ValidacaoException.class,
                    () -> produtor.revogar(tipo, alvo));
            assertTrue(falha.getMessage().contains(trecho));
        });
        assertEquals(antes, estado(tipo, alvo));
        assertEquals("INTENCAO", estadoCentral(evento.get()));
        assertEquals(0, contarComprovantes(evento.get()));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_REVOGACAO_PERFIL_ISOLAMENTO", matches = "true")
    void naoRegistraIntencaoParaAlvoDeOutraOrganizacao() throws Exception {
        Tipo tipo = tipo();
        long alvo = numero("ALVO");
        long outra = numero("OUTRA_ORGANIZACAO");
        assertTrue(outra != numero("ORGANIZACAO"));
        var antes = estado(tipo, alvo, outra);
        emRequisicao(() -> assertThrows(com.empresa.erp.core.exception.ValidacaoException.class,
                () -> produtor.revogar(tipo, alvo)));
        org.mockito.Mockito.verify(diario, org.mockito.Mockito.never()).registrar(
                org.mockito.ArgumentMatchers.argThat(e -> corresponde(e, tipo, alvo)), org.mockito.ArgumentMatchers.any());
        assertEquals(antes, estado(tipo, alvo, outra));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_REVOGACAO_PERFIL_NOVA_ATRIBUICAO", matches = "true")
    void intencaoAntigaNaoAlcancaNovaAtribuicaoLegitima() throws Exception {
        long alvo = numero("ALVO");
        var antes = estado(Tipo.USUARIO_PERFIL, alvo);
        var nova = new AtomicReference<Long>();
        var antiga = pausarParaRevogarECadastrar(Tipo.USUARIO_PERFIL, alvo, () -> {
            var dados = new com.empresa.erp.domain.acesso.usuarioPerfil.record.UsuarioPerfilRecord(
                    numero("USUARIO_ALVO"), numero("PERFIL_ALVO"));
            var resposta = atribuicoes.cadastrar(dados, org.springframework.web.util.UriComponentsBuilder.newInstance());
            assertNotNull(resposta.getHeaders().getLocation());
            String caminho = resposta.getHeaders().getLocation().getPath();
            nova.set(Long.valueOf(caminho.substring(caminho.lastIndexOf('/') + 1)));
        });
        assertNotNull(nova.get());
        assertTrue(nova.get() != alvo);
        assertEquals(0, estado(Tipo.USUARIO_PERFIL, nova.get()).status());
        assertEquals(2, estado(Tipo.USUARIO_PERFIL, alvo).status());
        assertEquals(1, contarComprovantes(antiga));
        conferirRevisaoResultante(antiga, antes.revisaoPerfil() + 1);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_REVOGACAO_PERFIL_REATIVACAO", matches = "true")
    void intencaoAntigaNaoRevogaPermissaoReativada() throws Exception {
        long alvo = numero("ALVO");
        var antes = estado(Tipo.PERFIL_PERMISSAO, alvo);
        var antiga = pausarParaRevogarECadastrar(Tipo.PERFIL_PERMISSAO, alvo, () -> {
            var dados = new com.empresa.erp.domain.acesso.perfilPermissao.record.PerfilPermissaoRecord(
                    numero("PERFIL_ALVO"), numero("PERMISSAO_ALVO"));
            var resposta = permissoes.cadastrar(dados, org.springframework.web.util.UriComponentsBuilder.newInstance());
            assertNotNull(resposta.getHeaders().getLocation());
            assertEquals("/perfil-permissao/" + alvo, resposta.getHeaders().getLocation().getPath());
        });
        var atual = estado(Tipo.PERFIL_PERMISSAO, alvo);
        assertEquals(0, atual.status());
        assertEquals(antes.revisao() + 2, atual.revisao());
        assertEquals(antes.revisaoPerfil() + 2, atual.revisaoPerfil());
        assertEquals(1, contarComprovantes(antiga));
        conferirRevisaoResultante(antiga, antes.revisaoPerfil() + 1);
    }

    private Evento pausarParaRevogarECadastrar(Tipo tipo, long alvo, Runnable cadastro) {
        var antiga = new AtomicReference<Evento>();
        var cadastrado = new java.util.concurrent.atomic.AtomicBoolean();
        org.mockito.Mockito.doAnswer(chamada -> {
            Object resultado = chamada.callRealMethod();
            Evento evento = chamada.getArgument(0);
            if (antiga.compareAndSet(null, evento)) {
                produtor.revogar(tipo, alvo);
                cadastro.run();
                cadastrado.set(true);
            }
            return resultado;
        }).when(diario).registrar(org.mockito.ArgumentMatchers.argThat(e -> corresponde(e, tipo, alvo)),
                org.mockito.ArgumentMatchers.any());

        emRequisicao(() -> assertTrue(!tentarSemNovoContexto(tipo, alvo)));
        assertNotNull(antiga.get());
        assertTrue(cadastrado.get(), "O cadastro autorizado precisa concluir antes da rejeição.");
        return antiga.get();
    }

    private void emReconciliacao(Runnable acao) {
        var requisicao = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(requisicao);
        try {
            origem.definirPlataforma();
            var operador = usuarios.buscarPorEmail(entrada("EMAIL_RECONCILIADOR"));
            assertNotNull(operador);
            var leitura = new org.springframework.transaction.support.TransactionTemplate(transacoesPlataforma);
            leitura.setReadOnly(true);
            var chaves = leitura.execute(status -> autoridadesPlataforma.buscarChavesPermissoesAtivasPorUsuario(
                    operador.getId(),
                    com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum.PLATAFORMA,
                    com.empresa.erp.domain.base.model.StatusEnum.ATIVO).stream()
                    .map(org.springframework.security.core.authority.SimpleGrantedAuthority::new).toList());
            assertNotNull(chaves);
            var principal = new UsuarioAutenticado(operador.getUsuario(), chaves);
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(principal, null, chaves));
            acao.run();
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
            requisicao.requestCompleted();
        }
    }

    private boolean tentarSemNovoContexto(Tipo tipo, long alvo) {
        try {
            produtor.revogar(tipo, alvo);
            return true;
        } catch (com.empresa.erp.core.exception.ValidacaoException | org.springframework.security.access.AccessDeniedException recusado) {
            return false;
        }
    }

    private boolean tentar(Tipo tipo, long alvo) {
        try {
            emRequisicao(() -> produtor.revogar(tipo, alvo));
            return true;
        } catch (com.empresa.erp.core.exception.ValidacaoException | org.springframework.security.access.AccessDeniedException recusado) {
            return false;
        }
    }

    private boolean corresponde(Evento evento, Tipo tipo, long alvo) {
        return evento != null && evento.tenant() == numero("TENANT") && evento.tipo() == tipo && evento.alvo() == alvo;
    }

    private static Tipo tipo() {
        Tipo tipo = Tipo.valueOf(entrada("TIPO"));
        assertTrue(tipo == Tipo.PERFIL || tipo == Tipo.USUARIO_PERFIL || tipo == Tipo.PERFIL_PERMISSAO);
        return tipo;
    }

    private static Estado estado(Tipo tipo, long alvo) throws Exception {
        return estado(tipo, alvo, numero("ORGANIZACAO"));
    }

    private static Estado estado(Tipo tipo, long alvo, long idOrganizacao) throws Exception {
        String sql = switch (tipo) {
            case PERFIL -> """
                    SELECT status, revisao_seguranca, revisao_seguranca FROM perfil
                    WHERE id = ? AND id_organizacao = ?
                    """;
            case USUARIO_PERFIL -> """
                    SELECT v.status, v.revisao_seguranca, p.revisao_seguranca
                    FROM usuario_perfil v JOIN perfil p ON p.id = v.id_perfil
                    WHERE v.id = ? AND p.id_organizacao = ?
                    """;
            case PERFIL_PERMISSAO -> """
                    SELECT v.status, v.revisao_seguranca, p.revisao_seguranca
                    FROM perfil_permissao v JOIN perfil p ON p.id = v.id_perfil
                    WHERE v.id = ? AND p.id_organizacao = ?
                    """;
            default -> throw new IllegalArgumentException("Tipo fora da fixture.");
        };
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement(sql)) {
            consulta.setLong(1, alvo);
            consulta.setLong(2, idOrganizacao);
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                return new Estado(linhas.getInt(1), linhas.getLong(2), linhas.getLong(3));
            }
        }
    }

    private static String estadoCentral(Evento evento) throws Exception {
        assertNotNull(evento);
        try (var conexao = central(); var consulta = conexao.prepareStatement("""
                SELECT estado FROM tenant_revogacao_seguranca WHERE tenant_id = ? AND evento_id = ?
                """)) {
            consulta.setLong(1, evento.tenant());
            consulta.setBytes(2, bytes(evento));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getString(1);
            }
        }
    }

    private static void conferirRevisaoResultante(Evento evento, long revisao) throws Exception {
        Long esperada = evento.tipo() == Tipo.PERFIL ? null : revisao;
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement("""
                SELECT revisao_perfil_resultante, HEX(recibo_sha256)
                FROM tenant_recibo_alteracao_seguranca WHERE tenant_id = ? AND evento_id = ?
                """)) {
            consulta.setLong(1, evento.tenant());
            consulta.setBytes(2, bytes(evento));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(esperada, linhas.getObject(1, Long.class));
                assertTrue(com.empresa.erp.domain.acesso.perfil.service.IntencaoRevogacaoPerfil.comprovanteCorresponde(
                        evento, linhas.getString(2).toLowerCase(java.util.Locale.ROOT), esperada));
            }
        }
        try (var conexao = central(); var consulta = conexao.prepareStatement("""
                SELECT revisao_perfil_resultante, HEX(recibo_sha256)
                FROM tenant_revogacao_seguranca WHERE tenant_id = ? AND evento_id = ? AND estado = 'CONFIRMADA'
                """)) {
            consulta.setLong(1, evento.tenant());
            consulta.setBytes(2, bytes(evento));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                assertEquals(esperada, linhas.getObject(1, Long.class));
                assertTrue(com.empresa.erp.domain.acesso.perfil.service.IntencaoRevogacaoPerfil.comprovanteCorresponde(
                        evento, linhas.getString(2).toLowerCase(java.util.Locale.ROOT), esperada));
            }
        }
    }

    private static int contarComprovantes(Evento evento) throws Exception {
        try (var conexao = empresarial(); var consulta = conexao.prepareStatement("""
                SELECT COUNT(*) FROM tenant_recibo_alteracao_seguranca WHERE tenant_id = ? AND evento_id = ?
                """)) {
            consulta.setLong(1, evento.tenant());
            consulta.setBytes(2, bytes(evento));
            try (var linhas = consulta.executeQuery()) {
                assertTrue(linhas.next());
                return linhas.getInt(1);
            }
        }
    }

    private static java.sql.Connection central() throws Exception {
        return OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_AUDITORIA",
                "erpdptcentralfixture[a-z0-9_]{1,37}", true);
    }

    private static java.sql.Connection empresarial() throws Exception {
        return OnboardingMySqlIsoladoFixture.conectar(PREFIXO + "EMPRESA", "erpdpttenant[a-z0-9_]{1,45}", true);
    }

    private record Estado(int status, long revisao, long revisaoPerfil) {
    }

    private static final class FalhaComprovante extends RuntimeException {
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class ComprovanteInterrompido {
        private static final ThreadLocal<FalhaComprovante> FALHA = new ThreadLocal<>();

        @org.springframework.context.annotation.Bean
        static org.springframework.beans.factory.config.BeanPostProcessor interromperComprovante() {
            return new org.springframework.beans.factory.config.BeanPostProcessor() {
                @Override
                public Object postProcessBeforeInitialization(Object bean, String name) {
                    if ("tenantEntityManagerFactory".equals(name)
                            && bean instanceof org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean fabrica) {
                        var propriedades = new java.util.HashMap<>(fabrica.getJpaPropertyMap());
                        propriedades.put("hibernate.session_factory.statement_inspector",
                                (org.hibernate.resource.jdbc.spi.StatementInspector) sql -> {
                                    var falha = FALHA.get();
                                    String comando = sql.stripLeading().toLowerCase(java.util.Locale.ROOT);
                                    if (falha != null && comando.startsWith("insert into tenant_recibo_alteracao_seguranca")) {
                                        throw falha;
                                    }
                                    return sql;
                                });
                        fabrica.setJpaPropertyMap(propriedades);
                    }
                    return bean;
                }
            };
        }
    }


    private static long numero(String chave) {
        return Long.parseLong(entrada(chave));
    }

    private static String entrada(String chave) {
        return OnboardingMySqlIsoladoFixture.ambiente(PREFIXO + chave);
    }

    private static byte[] bytes(Evento evento) {
        return ByteBuffer.allocate(16).putLong(evento.id().getMostSignificantBits())
                .putLong(evento.id().getLeastSignificantBits()).array();
    }
}
