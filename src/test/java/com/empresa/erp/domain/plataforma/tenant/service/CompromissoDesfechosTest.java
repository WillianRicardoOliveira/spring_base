package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

class CompromissoDesfechosTest {
    @Test
    void percorreMaisDeDezMilComDigestIndependenteDoTamanhoDaPagina() {
        var marco = marco(10_050);
        var uma = DiarioRevogacaoTenant.calcularCompromisso(marco, cursor -> pagina(cursor, 127, 10_050), () -> true);
        var outra = DiarioRevogacaoTenant.calcularCompromisso(marco, cursor -> pagina(cursor, 256, 10_050), () -> true);
        assertTrue(uma.isPresent());
        assertEquals(uma, outra);
    }

    @Test
    void rejeitaLacunaEExpiracaoEntrePaginas() {
        var marco = marco(257);
        assertTrue(DiarioRevogacaoTenant.calcularCompromisso(marco,
                cursor -> cursor == 0 ? pagina(0, 256, 257) : List.of(), () -> true).isEmpty());
        var vigente = new AtomicBoolean(true);
        assertTrue(DiarioRevogacaoTenant.calcularCompromisso(marco, cursor -> {
            vigente.set(false);
            return pagina(cursor, 256, 257);
        }, vigente::get).isEmpty());
    }

    @Test
    void novoMarcoNaoAproveitaCompromissoDosMesmosDesfechos() {
        var original = marco(257);
        var alterado = new ControleReconciliacaoSegurancaTenant.Marco(1, 2, 4, 5, 257, original.ancora());
        assertNotEquals(DiarioRevogacaoTenant.calcularCompromisso(original, a -> pagina(a, 256, 257), () -> true),
                DiarioRevogacaoTenant.calcularCompromisso(alterado, a -> pagina(a, 256, 257), () -> true));
    }

    private static ControleReconciliacaoSegurancaTenant.Marco marco(long ultima) {
        return new ControleReconciliacaoSegurancaTenant.Marco(1, 2, 3, 5, ultima, UUID.randomUUID());
    }

    private static List<Object[]> pagina(long cursor, int limite, long ultima) {
        return LongStream.rangeClosed(cursor + 1, Math.min(cursor + limite, ultima))
                .mapToObj(i -> new Object[]{i, Long.toHexString(i), "SESSAO", "a".repeat(64),
                        "CONFIRMADA", "b".repeat(64), null, null, null, null}).toList();
    }
}
