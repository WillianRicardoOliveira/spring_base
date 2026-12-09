package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Origem;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;
import com.empresa.erp.domain.plataforma.tenant.service.EncerramentoSemEfeitoVinculo.Destino;
import com.empresa.erp.domain.plataforma.tenant.service.EncerramentoSemEfeitoVinculo.Observacao;

class EncerramentoSemEfeitoVinculoTest {
    private final Evento evento = new Evento(1, UUID.randomUUID(), Tipo.VINCULO_ORGANIZACIONAL, 2, 3L, 4L,
            Origem.EMPRESARIAL, null, 5L, null, 6, "a".repeat(64));
    private final Destino destino = new Destino(1, 7, UUID.randomUUID(), 8);

    @Test
    void exigeObservacaoDaIdentidadeRevisaoEInstanciaOriginais() {
        assertTrue(EncerramentoSemEfeitoVinculo.corresponde(evento, observacao(destino, 6, true, "b".repeat(64)), destino));
        var outraInstancia = new Destino(1, 7, UUID.randomUUID(), 8);
        assertFalse(EncerramentoSemEfeitoVinculo.corresponde(evento,
                observacao(outraInstancia, 6, true, "b".repeat(64)), destino));
        assertFalse(EncerramentoSemEfeitoVinculo.corresponde(evento, observacao(destino, 5, true, "b".repeat(64)), destino));
        assertFalse(EncerramentoSemEfeitoVinculo.corresponde(evento, observacao(destino, 8, true, "b".repeat(64)), destino));
    }

    @Test
    void ausenciaDeReciboNaoSubstituiBloqueioDuravelOuEstadoOriginal() {
        assertFalse(EncerramentoSemEfeitoVinculo.corresponde(evento, null, destino));
        assertFalse(EncerramentoSemEfeitoVinculo.corresponde(evento, observacao(destino, 6, true, null), destino));
        assertFalse(EncerramentoSemEfeitoVinculo.corresponde(evento, observacao(destino, 6, false, "b".repeat(64)), destino));
    }

    private Observacao observacao(Destino observado, long revisao, boolean ativo, String bloqueio) {
        return new Observacao(observado, evento.id(), evento.digest(), evento.alvo(), evento.relacionado(),
                evento.organizacao(), revisao, ativo, bloqueio);
    }
}
