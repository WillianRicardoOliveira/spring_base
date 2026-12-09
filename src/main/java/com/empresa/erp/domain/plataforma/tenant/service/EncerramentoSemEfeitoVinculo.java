package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.UUID;

import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

/** Regras de validação da observação de um bloqueio durável do evento no banco empresarial. */
public final class EncerramentoSemEfeitoVinculo {
    private EncerramentoSemEfeitoVinculo() {
    }

    public static boolean corresponde(Evento evento, Observacao observacao, Destino destinoAutorizado) {
        return evento != null && evento.tipo() == Tipo.VINCULO_ORGANIZACIONAL
                && observacao != null && destinoAutorizado != null
                && evento.tenant() == destinoAutorizado.tenant()
                && destinoAutorizado.equals(observacao.destino())
                && evento.id().equals(observacao.evento())
                && evento.digest().equals(observacao.digestIntencao())
                && evento.alvo() == observacao.usuario()
                && evento.relacionado() == observacao.vinculo()
                && evento.organizacao() == observacao.organizacao()
                && evento.revisao() == observacao.revisaoObservada()
                && observacao.vinculoAtivo()
                && observacao.bloqueioSha256() != null
                && observacao.bloqueioSha256().matches("[0-9a-f]{64}");
    }

    public record Destino(long tenant, long localizacao, UUID instancia, long revisaoCatalogo) {
        public Destino {
            if (tenant <= 0 || localizacao <= 0 || instancia == null || revisaoCatalogo <= 0) {
                throw new IllegalArgumentException("Destino de encerramento invalido.");
            }
        }
    }

    public record Observacao(Destino destino, UUID evento, String digestIntencao,
            long usuario, long vinculo, long organizacao, long revisaoObservada, boolean vinculoAtivo,
            String bloqueioSha256) {
    }
}
