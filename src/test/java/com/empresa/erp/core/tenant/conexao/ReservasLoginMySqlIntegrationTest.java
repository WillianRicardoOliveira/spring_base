package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.empresa.erp.ApplicationDptIsolado;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.repository.UsuarioLoginTentativaRepository.ResultadoTentativa;
import com.empresa.erp.domain.plataforma.acesso.usuarioLoginTentativa.repository.UsuarioLoginTentativaPlataformaRepository;

@SpringBootTest(classes = ApplicationDptIsolado.class, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.tenant.isolado.execucao-autorizada=false")
@EnabledIfEnvironmentVariable(named = "DPT_IT_RESERVAS_LOGIN_ISOLADO", matches = "true")
@Timeout(45)
@org.junit.jupiter.api.Tag("integracao-externa")
class ReservasLoginMySqlIntegrationTest {

    @Autowired
    private UsuarioLoginTentativaPlataformaRepository reservas;
    @Autowired
    private com.empresa.erp.domain.acesso.usuarioLoginTentativa.repository.UsuarioLoginTentativaRepository empresariais;
    @Autowired
    private com.empresa.erp.core.tenant.contexto.ContextoTenant contextoTenant;

    @Autowired
    private org.springframework.core.env.Environment ambienteAplicacao;

    @org.junit.jupiter.api.BeforeEach
    void validarCatalogo() {
        OnboardingMySqlIsoladoFixture.conferirCatalogoDaAplicacao(ambienteAplicacao);
    }

    @Test
    void concorrenciaRespeitaOLimiteERejeitaConsumoRepetido() throws Exception {
        String email = emailSintetico();
        var executor = Executors.newFixedThreadPool(6);
        var inicio = new CountDownLatch(1);
        Callable<Optional<UUID>> concorrer = () -> {
            assertTrue(inicio.await(5, TimeUnit.SECONDS));
            return reservas.reservarTentativa(email, 3, 30000);
        };
        try {
            var chamadas = new ArrayList<java.util.concurrent.Future<Optional<UUID>>>();
            for (int i = 0; i < 6; i++) {
                chamadas.add(executor.submit(concorrer));
            }
            inicio.countDown();
            var admitidas = new ArrayList<UUID>();
            for (var chamada : chamadas) {
                chamada.get(10, TimeUnit.SECONDS).ifPresent(admitidas::add);
            }
            assertEquals(3, admitidas.size());
            assertEquals(3, admitidas.stream().distinct().count());
            for (UUID id : admitidas) {
                assertTrue(reservas.consumirTentativa(email, id, ResultadoTentativa.FALHA_CREDENCIAL, 3, 15));
                assertFalse(reservas.consumirTentativa(email, id, ResultadoTentativa.FALHA_CREDENCIAL, 3, 15));
            }
            assertTrue(reservas.reservarTentativa(email, 3, 30000).isEmpty());
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }


    @Test
    void expiracaoPeloRelogioDoMysqlImpedeConsumoEPermiteManutencao() throws Exception {
        String email = emailSintetico();
        UUID vencida = reservas.reservarTentativa(email, 3, 1000).orElseThrow();
        long inicio = System.nanoTime();
        Optional<Boolean> estado = estadoReserva(vencida);
        while (estado.equals(Optional.of(false)) && System.nanoTime() - inicio < TimeUnit.SECONDS.toNanos(6)) {
            Thread.sleep(50);
            estado = estadoReserva(vencida);
        }
        assertEquals(Optional.of(true), estado, "Expiração não observada no MySQL.");
        assertFalse(reservas.consumirTentativa(email, vencida, ResultadoTentativa.SUCESSO, 3, 15));
        String outroEmail = emailSintetico();
        UUID valida = reservas.reservarTentativa(outroEmail, 3, 30000).orElseThrow();
        try {
            reservas.excluirLoteReservasVencidas();
            assertTrue(estadoReserva(vencida).isEmpty());
            assertEquals(Optional.of(false), estadoReserva(valida));
        } finally {
            // A liberação exercita a mesma operação usada em falhas operacionais.
            reservas.consumirTentativa(outroEmail, valida, ResultadoTentativa.ABANDONADA, 3, 15);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_RESERVAS_LOGIN_TENANTS", matches = "true")
    void disputaEmpresarialNaoOcupaVagasDeOutroTenantNemDaPlataforma() throws Exception {
        long tenantA = tenantDaFixture("A");
        long tenantB = tenantDaFixture("B");
        assertTrue(tenantA != tenantB);
        String email = emailSintetico();
        var executor = Executors.newFixedThreadPool(5);
        var inicio = new CountDownLatch(1);
        var admitidas = new java.util.concurrent.ConcurrentLinkedQueue<UUID>();
        try {
            var chamadas = new ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 5; i++) {
                chamadas.add(executor.submit(() -> {
                    assertTrue(inicio.await(5, TimeUnit.SECONDS));
                    contextoTenant.executarManutencao(tenantA,
                            () -> empresariais.reservarTentativa(email, 3, 30000).ifPresent(admitidas::add));
                    return null;
                }));
            }
            inicio.countDown();
            for (var chamada : chamadas) {
                chamada.get(10, TimeUnit.SECONDS);
            }
            assertEquals(3, admitidas.size());
            assertEquals(3, admitidas.stream().distinct().count());
            UUID chaveA = admitidas.element();
            contextoTenant.executarManutencao(tenantB, () -> {
                assertFalse(empresariais.consumirTentativa(email, chaveA, ResultadoTentativa.SUCESSO, 3, 15));
                UUID chaveB = empresariais.reservarTentativa(email, 3, 30000).orElseThrow();
                assertTrue(empresariais.consumirTentativa(email, chaveB, ResultadoTentativa.ABANDONADA, 3, 15));
            });
            assertFalse(reservas.consumirTentativa(email, chaveA, ResultadoTentativa.SUCESSO, 3, 15));
            UUID central = reservas.reservarTentativa(email, 3, 30000).orElseThrow();
            assertTrue(reservas.consumirTentativa(email, central, ResultadoTentativa.ABANDONADA, 3, 15));
            contextoTenant.executarManutencao(tenantA, () -> {
                assertTrue(empresariais.reservarTentativa(email, 3, 30000).isEmpty());
                assertTrue(empresariais.consumirTentativa(email, chaveA, ResultadoTentativa.SUCESSO, 3, 15));
                assertFalse(empresariais.consumirTentativa(email, chaveA, ResultadoTentativa.SUCESSO, 3, 15));
            });
        } finally {
            executor.shutdownNow();
            try {
                assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
            } finally {
                contextoTenant.executarManutencao(tenantA, () -> admitidas.forEach(chave ->
                        empresariais.consumirTentativa(email, chave, ResultadoTentativa.ABANDONADA, 3, 15)));
            }
        }
    }

    private static long tenantDaFixture(String sufixo) {
        String valor = OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_JPA_TENANT_" + sufixo + "_ID");
        assertTrue(valor.matches("[1-9][0-9]{0,17}"), "Tenant isolado inválido.");
        return Long.parseLong(valor);
    }


    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_RESERVAS_LOGIN_TENANTS", matches = "true")
    void manutencaoEmpresarialRemoveSoExpiradasNaUnidadeCorreta() throws Exception {
        long tenantA = tenantDaFixture("A");
        long tenantB = tenantDaFixture("B");
        assertTrue(tenantA != tenantB);
        String email = emailSintetico();
        var a = new java.util.concurrent.atomic.AtomicReference<UUID>();
        var b = new java.util.concurrent.atomic.AtomicReference<UUID>();
        contextoTenant.executarManutencao(tenantA,
                () -> a.set(empresariais.reservarTentativa(email, 3, 1000).orElseThrow()));
        contextoTenant.executarManutencao(tenantB,
                () -> b.set(empresariais.reservarTentativa(email, 3, 30000).orElseThrow()));
        try {
            long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
            Optional<Boolean> estado = estadoReserva(a.get(), "DPT_IT_ONBOARDING_RECIBO_A", "erpdptonboard[a-z0-9_]{1,48}");
            while (estado.equals(Optional.of(false)) && System.nanoTime() < limite) {
                Thread.sleep(50);
                estado = estadoReserva(a.get(), "DPT_IT_ONBOARDING_RECIBO_A", "erpdptonboard[a-z0-9_]{1,48}");
            }
            assertEquals(Optional.of(true), estado);
            contextoTenant.executarManutencao(tenantA, () -> {
                assertFalse(empresariais.consumirTentativa(email, a.get(), ResultadoTentativa.SUCESSO, 3, 15));
                empresariais.excluirLoteReservasVencidas();
            });
            assertTrue(estadoReserva(a.get(), "DPT_IT_ONBOARDING_RECIBO_A", "erpdptonboard[a-z0-9_]{1,48}").isEmpty());
            assertEquals(Optional.of(false),
                    estadoReserva(b.get(), "DPT_IT_ONBOARDING_RECIBO_B", "erpdptonboard[a-z0-9_]{1,48}"));
            contextoTenant.executarManutencao(tenantA, () -> {
                UUID nova = empresariais.reservarTentativa(email, 3, 30000).orElseThrow();
                assertTrue(empresariais.consumirTentativa(email, nova, ResultadoTentativa.ABANDONADA, 3, 15));
            });
        } finally {
            contextoTenant.executarManutencao(tenantB,
                    () -> empresariais.consumirTentativa(email, b.get(), ResultadoTentativa.ABANDONADA, 3, 15));
        }
    }

    private static Optional<Boolean> estadoReserva(UUID reserva) throws Exception {
        return estadoReserva(reserva, "DPT_IT_ONBOARDING_AUDITORIA", "erpdptcentralfixture[a-z0-9_]{1,37}");
    }

    private static Optional<Boolean> estadoReserva(UUID reserva, String prefixo, String padrao) throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar(prefixo, padrao, true);
                var consulta = conexao.prepareStatement("""
                        SELECT expira_em <= UTC_TIMESTAMP(6) FROM usuario_login_tentativa_reserva WHERE id = ?
                        """)) {
            consulta.setBytes(1, binario(reserva));
            try (var linha = consulta.executeQuery()) {
                return linha.next() ? Optional.of(linha.getBoolean(1)) : Optional.empty();
            }
        } catch (java.sql.SQLException falha) {
            throw new AssertionError("Falha na leitura da expiração isolada.");
        }
    }

    private static byte[] binario(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    private static String emailSintetico() {
        return "dpt-reserva-" + UUID.randomUUID() + "@onboarding.invalid";
    }
}
