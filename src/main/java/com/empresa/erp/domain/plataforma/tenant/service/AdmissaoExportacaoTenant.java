package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.Set;
import java.util.UUID;

/** Valida a segregação e o vínculo da aprovação. Não cria tarefas de exportação. */
public final class AdmissaoExportacaoTenant {

    private AdmissaoExportacaoTenant() {
    }

    public static boolean podeAdmitir(Pedido pedido, Aprovacao aprovacao, PoliticaComprovada politica) {
        return pedido != null && aprovacao != null && politica != null
                && aprovacao.aprovador() != pedido.solicitante() && pedido.equals(aprovacao.pedido())
                && politica.tenant() == pedido.tenant() && politica.solicitante() == pedido.solicitante()
                && politica.aprovador() == aprovacao.aprovador() && politica.escopoPermitido().containsAll(pedido.escopo())
                && politica.destinatarioVerificado().equals(pedido.destinatario())
                && politica.destinoVerificado().equals(pedido.destino())
                && politica.solicitanteAutorizado() && politica.aprovadorAutorizado()
                && politica.entregaCifrada() && politica.auditoriaObrigatoria();
    }

    public record Pedido(UUID id, long tenant, long solicitante, long revisao, Set<String> escopo,
            UUID destinatario, UUID destino) {
        public Pedido {
            if (id == null || tenant <= 0 || solicitante <= 0 || revisao <= 0 || destinatario == null || destino == null) {
                throw new IllegalArgumentException("Pedido de exportacao invalido.");
            }
            escopo = Set.copyOf(escopo);
            if (escopo.isEmpty() || escopo.size() > 64 || escopo.stream().anyMatch(c -> !c.matches("[A-Z0-9_]{1,40}"))) {
                throw new IllegalArgumentException("Escopo de exportacao invalido.");
            }
        }
    }

    public record Aprovacao(long aprovador, Pedido pedido) {
        public Aprovacao {
            if (aprovador <= 0 || pedido == null) {
                throw new IllegalArgumentException("Aprovacao de exportacao invalida.");
            }
        }
    }

    /** Prova interna de política vigente e identidades verificadas, jamais construída diretamente de uma requisição. */
    public record PoliticaComprovada(long tenant, long solicitante, long aprovador, Set<String> escopoPermitido, UUID destinatarioVerificado,
            UUID destinoVerificado, boolean solicitanteAutorizado, boolean aprovadorAutorizado,
            boolean entregaCifrada, boolean auditoriaObrigatoria) {
        public PoliticaComprovada {
            if (tenant <= 0 || solicitante <= 0 || aprovador <= 0 || destinatarioVerificado == null || destinoVerificado == null) {
                throw new IllegalArgumentException("Politica de exportacao invalida.");
            }
            escopoPermitido = Set.copyOf(escopoPermitido);
        }
    }
}
