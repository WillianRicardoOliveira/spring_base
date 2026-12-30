package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

@EnabledOnOs(OS.WINDOWS)
@Timeout(30)
class ResolvedorCredencialBancoTenantDpapiTest {

    private static final String FALHA_SANITIZADA = "Fonte de credenciais empresariais indisponivel.";
    private static final Path DIRETORIO_NAO_UTILIZADO = Path.of("C:/dpt-dpapi-fixture-nao-utilizada");

    @Test
    void rejeitaDiretoriosRelativosOuComTravessiaAntesDeLerArquivos() {
        assertThatThrownBy(() -> adaptador(Path.of("credenciais"), Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> adaptador(
                DIRETORIO_NAO_UTILIZADO.resolve("../credenciais"), Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejeitaIdentificadoresInvalidosAntesDeAcessarDiretorio() {
        var adaptador = adaptador(DIRETORIO_NAO_UTILIZADO, Duration.ofSeconds(1));
        assertThat(adaptador.resolver("a\nb")).isEmpty();
        assertThat(adaptador.resolver("a".repeat(256))).isEmpty();
        assertThat(adaptador.confirmarAutorizacao("referencia", "v1\r")).isFalse();
    }

    @Test
    void timeoutRetemVagaAteConfirmacaoDaSaidaDoSubprocesso() throws Exception {
        var adaptador = adaptador(DIRETORIO_NAO_UTILIZADO, Duration.ofSeconds(3));
        Process subprocesso = mock(Process.class);
        var saida = new CompletableFuture<Process>();
        when(subprocesso.isAlive()).thenReturn(true);
        when(subprocesso.onExit()).thenReturn(saida);
        var iniciou = new CountDownLatch(1);
        var cancelou = new CountDownLatch(1);

        // Exercita o controle de execução existente sem iniciar PowerShell.
        // O subprocesso simulado permanece vivo após a solicitação de parada.
        CompletableFuture<Throwable> primeira = CompletableFuture.supplyAsync(() -> {
            try {
                executarControlado(adaptador, processos -> {
                    processos.set(subprocesso);
                    iniciou.countDown();
                    try {
                        new CountDownLatch(1).await(10, TimeUnit.SECONDS);
                        throw new AssertionError("O trabalho não recebeu cancelamento.");
                    } catch (InterruptedException esperado) {
                        cancelou.countDown();
                        throw esperado;
                    }
                });
                return new AssertionError("O trabalho expirado retornou sucesso.");
            } catch (Exception falha) {
                return falha;
            }
        });

        try {
            assertThat(iniciou.await(5, TimeUnit.SECONDS)).isTrue();
            verificarSaturacao(adaptador);
            assertThat(primeira.get(6, TimeUnit.SECONDS))
                    .isInstanceOf(IllegalStateException.class).hasMessage(FALHA_SANITIZADA);
            assertThat(cancelou.await(5, TimeUnit.SECONDS)).isTrue();
            verify(subprocesso).destroyForcibly();
            verificarSaturacao(adaptador);
            saida.complete(subprocesso);
            await().atMost(Duration.ofSeconds(4)).until(() -> {
                try {
                    return Boolean.TRUE.equals(executarControlado(adaptador, processos -> true));
                } catch (IllegalStateException ocupada) {
                    return false;
                }
            });
        } finally {
            saida.complete(subprocesso);
            primeira.get(12, TimeUnit.SECONDS);
        }
    }

    private static void verificarSaturacao(ResolvedorCredencialBancoTenantDpapi adaptador) {
        var executou = new AtomicBoolean();
        assertThatThrownBy(() -> executarControlado(adaptador, processos -> {
            executou.set(true);
            return true;
        })).isInstanceOf(IllegalStateException.class).hasMessage(FALHA_SANITIZADA);
        assertThat(executou).isFalse();
    }

    /*
     * Único acesso à implementação privada, para observar a vaga com uma saída
     * controlável. A API pública e os arquivos são exercitados pelos casos opt-in.
     */
    @SuppressWarnings("unchecked")
    private static Object executarControlado(ResolvedorCredencialBancoTenantDpapi adaptador,
            TrabalhoSimulado trabalho) throws Exception {
        var metodo = Arrays.stream(ResolvedorCredencialBancoTenantDpapi.class.getDeclaredMethods())
                .filter(candidato -> candidato.getName().equals("executar"))
                .findFirst().orElseThrow();
        Class<?> tipo = metodo.getParameterTypes()[0];
        Object operacao = Proxy.newProxyInstance(tipo.getClassLoader(), new Class<?>[]{tipo},
                (proxy, chamada, args) -> trabalho.executar((AtomicReference<Process>) args[0]));
        metodo.setAccessible(true);
        try {
            return metodo.invoke(adaptador, operacao);
        } catch (InvocationTargetException invocacao) {
            if (invocacao.getCause() instanceof Exception falha) {
                throw falha;
            }
            throw invocacao;
        }
    }

    private static ResolvedorCredencialBancoTenantDpapi adaptador(Path diretorio, Duration prazo) {
        return new ResolvedorCredencialBancoTenantDpapi(diretorio, prazo, 1);
    }

    @FunctionalInterface
    private interface TrabalhoSimulado {
        Object executar(AtomicReference<Process> processos) throws Exception;
    }

    /**
     * As fixtures são provisionadas por um operador, fora do repositório,
     * com DPAPI CurrentUser e ACL somente leitura para a identidade dos testes.
     * Cada caso usa referências sintéticas, sem credenciais de banco reais.
     */
    @Nested
    @EnabledIfSystemProperty(named = "dpt.dpapi.it", matches = "true")
    @org.junit.jupiter.api.Tag("integracao-externa")
    class RegistrosProtegidos {

        @Test
        void resolveSomenteAVersaoVigenteEMantemSobreposicaoExplicitaSemLerSenha() {
            var fonte = fonte();
            var vigente = fonte.resolver("rotacao").orElseThrow();
            assertThat(vigente.identificadorVersao()).isEqualTo("v2");
            assertThat(vigente.senha().isEmpty()).isFalse();

            // A fixture não possui arquivo de credencial para v1. A autorização
            // explícita ainda precisa ser lida com sucesso durante a sobreposição.
            assertThat(fonte.confirmarAutorizacao("rotacao", "v1")).isTrue();
            assertThat(fonte.confirmarAutorizacao("rotacao", "v2")).isTrue();
            assertThat(fonte.confirmarAutorizacao("rotacao", "v3")).isFalse();
            assertThat(fonte.confirmarAutorizacao("outro-tenant", "v1")).isFalse();
        }

        @Test
        void recusaRevogacaoAusenciaTravessiaEReaproveitamentoDeOutroRegistro() {
            var fonte = fonte();
            assertThat(fonte.resolver("revogada")).isEmpty();
            assertThat(fonte.confirmarAutorizacao("revogada", "v1")).isFalse();
            assertThat(fonte.resolver("sem-credencial-vigente")).isEmpty();
            assertThat(fonte.resolver("inexistente")).isEmpty();
            assertThat(fonte.resolver("../rotacao")).isEmpty();
            assertThat(fonte.confirmarAutorizacao("rotacao", "../v1")).isFalse();
            verificarFalhaSanitizada(fonte, "registro-de-outra-referencia");
            verificarFalhaSanitizada(fonte, "credencial-de-outra-versao");
        }

        @Test
        void rejeitaBlobAcimaDoLimiteERegistrosQueNaoPodemSerAbertosComSeguranca() {
            var fonte = fonte();
            verificarFalhaSanitizada(fonte, "blob-grande");
            verificarFalhaSanitizada(fonte, "json-invalido");
            verificarFalhaSanitizada(fonte, "link-autorizacao");
        }

        private void verificarFalhaSanitizada(ResolvedorCredencialBancoTenantDpapi fonte, String referencia) {
            assertThatThrownBy(() -> fonte.resolver(referencia))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(FALHA_SANITIZADA)
                    .hasNoCause();
        }

        private ResolvedorCredencialBancoTenantDpapi fonte() {
            org.junit.jupiter.api.Assumptions.abort("Integração com registros DPAPI externos desabilitada.");

            String caminho = System.getenv("DPT_DPAPI_IT_DIRETORIO");
            if (caminho == null || caminho.isBlank()) {
                throw new IllegalStateException("Diretório opt-in de fixtures DPAPI ausente.");
            }
            return adaptador(Path.of(caminho), Duration.ofSeconds(8));
        }
    }
}
