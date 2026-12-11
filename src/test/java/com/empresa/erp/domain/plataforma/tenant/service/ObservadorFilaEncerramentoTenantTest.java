package com.empresa.erp.domain.plataforma.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;
import java.util.stream.Collectors;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class ObservadorFilaEncerramentoTenantTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final PlatformTransactionManager transacoes =
            mock(PlatformTransactionManager.class);
    private final ApplicationEventPublisher eventos =
            mock(ApplicationEventPublisher.class);
    private final EntityManager central = mock(EntityManager.class);
    private final Query query = mock(Query.class, RETURNS_SELF);
    private final ObservadorFilaEncerramentoTenant observador =
            new ObservadorFilaEncerramentoTenant(
                    transacoes, eventos, 1_000, 1_000, 1_000, registry);

    @BeforeEach
    void configurar() {
        ReflectionTestUtils.setField(observador, "central", central);
        when(transacoes.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(ignorado -> new SimpleTransactionStatus(true));
        when(central.createNativeQuery(anyString())).thenReturn(query);
    }

    @Test
    void publicaAsQuatroContagensComUmaTagLimitada() {
        when(query.getSingleResult()).thenReturn(new Object[] {2L, 3L, 4L, 5L});

        observador.observar();

        assertThat(registry.find("erp.dpt.encerramento.fila").meters())
                .hasSize(4);
        assertThat(valor("ANDAMENTO")).isEqualTo(2.0);
        assertThat(valor("RECONCILIACAO")).isEqualTo(3.0);
        assertThat(valor("DESPACHOS_EXPIRADOS")).isEqualTo(4.0);
        assertThat(valor("EFEITOS_INDETERMINADOS")).isEqualTo(5.0);
        assertThat(disponivel()).isEqualTo(1.0);
        assertThat(ultimaLeitura()).isPositive();

        var chaves = registry.find("erp.dpt.encerramento.fila").meters()
                .stream()
                .flatMap(medidor -> medidor.getId().getTags().stream())
                .map(tag -> tag.getKey())
                .collect(Collectors.toSet());
        assertThat(chaves).containsExactly("tipo");
    }

    @Test
    void invalidaSnapshotNaFalhaEMostraNovosValoresAoRecuperar() {
        when(query.getSingleResult())
                .thenReturn(new Object[] {2L, 3L, 4L, 5L})
                .thenThrow(new IllegalStateException("Falha sintética."))
                .thenReturn(new Object[] {7L, 8L, 9L, 10L});

        observador.observar();
        double ultimaLeituraValida = ultimaLeitura();

        observador.observar();

        assertThat(disponivel()).isEqualTo(0.0);
        assertThat(valor("ANDAMENTO")).isNaN();
        assertThat(valor("RECONCILIACAO")).isNaN();
        assertThat(valor("DESPACHOS_EXPIRADOS")).isNaN();
        assertThat(valor("EFEITOS_INDETERMINADOS")).isNaN();
        assertThat(ultimaLeitura()).isEqualTo(ultimaLeituraValida);

        observador.observar();

        assertThat(disponivel()).isEqualTo(1.0);
        assertThat(valor("ANDAMENTO")).isEqualTo(7.0);
        assertThat(valor("RECONCILIACAO")).isEqualTo(8.0);
        assertThat(valor("DESPACHOS_EXPIRADOS")).isEqualTo(9.0);
        assertThat(valor("EFEITOS_INDETERMINADOS")).isEqualTo(10.0);
    }

    @Test
    void alertaIndisponibilidadeUmaVezERearmaAposRecuperacao() {
        when(query.getSingleResult())
                .thenThrow(new IllegalStateException("Falha sintética."))
                .thenThrow(new IllegalStateException("Falha sintética."))
                .thenReturn(new Object[] {0L, 0L, 0L, 0L})
                .thenThrow(new IllegalStateException("Falha sintética."));

        observador.observar();
        observador.observar();
        observador.observar();
        observador.observar();

        verify(eventos, times(2)).publishEvent(
                any(ObservadorFilaEncerramentoTenant.AlertaFila.class));
    }

    @Test
    void alertaUmaVezEnquantoAtivoERarmaAposNormalizacao() {
        when(query.getSingleResult())
                .thenReturn(new Object[] {1_000L, 0L, 0L, 0L})
                .thenReturn(new Object[] {1_001L, 0L, 0L, 0L})
                .thenReturn(new Object[] {999L, 0L, 0L, 0L})
                .thenReturn(new Object[] {1_000L, 0L, 0L, 0L});

        observador.observar();
        observador.observar();
        observador.observar();
        observador.observar();

        verify(eventos, times(2)).publishEvent(
                any(ObservadorFilaEncerramentoTenant.AlertaFila.class));
    }

    @Test
    void tentaPublicarNovamenteQuandoPublicacaoLocalFalha() {
        when(query.getSingleResult())
                .thenReturn(new Object[] {1_000L, 0L, 0L, 0L})
                .thenReturn(new Object[] {1_000L, 0L, 0L, 0L});
        doThrow(new IllegalStateException("Falha sintética."))
                .doNothing()
                .when(eventos)
                .publishEvent(any(ObservadorFilaEncerramentoTenant.AlertaFila.class));

        observador.observar();
        observador.observar();

        verify(eventos, times(2)).publishEvent(
                any(ObservadorFilaEncerramentoTenant.AlertaFila.class));
    }

    private double valor(String tipo) {
        return registry.get("erp.dpt.encerramento.fila")
                .tag("tipo", tipo)
                .gauge()
                .value();
    }

    private double disponivel() {
        return registry.get("erp.dpt.encerramento.observacao.disponivel")
                .gauge()
                .value();
    }

    private double ultimaLeitura() {
        return registry.get(
                "erp.dpt.encerramento.observacao.ultima_leitura_epoch_seconds")
                .gauge()
                .value();
    }
}
