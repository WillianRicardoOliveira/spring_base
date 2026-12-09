package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.HashSet;
import java.util.Objects;

/** Compara o grafo efetivo autenticado com a leitura independente do destino. */
public final class AutorizacoesEfetivasRecuperacao {
    private AutorizacoesEfetivasRecuperacao() {
    }

    public static boolean conferem(Leitura autenticada, Leitura observada) {
        return autenticada != null && observada != null
                && autenticada.escopo().equals(observada.escopo())
                && autenticada.completa() && observada.completa()
                && autenticada.superficies().containsAll(java.util.EnumSet.allOf(Superficie.class))
                && autenticada.superficies().equals(observada.superficies())
                && autenticada.concessoes().size() == observada.concessoes().size()
                && new HashSet<>(autenticada.concessoes()).equals(new HashSet<>(observada.concessoes()));
    }

    public record Escopo(ControleReconciliacaoSegurancaTenant.Marco marco, long localizacao, java.util.UUID instancia) {
        public Escopo {
            Objects.requireNonNull(marco);
            Objects.requireNonNull(instancia);
            if (localizacao <= 0) {
                throw new IllegalArgumentException("Destino de autorizacoes invalido.");
            }
        }
    }

    public record Leitura(Escopo escopo, boolean completa, java.util.Set<Superficie> superficies, java.util.List<Concessao> concessoes) {
        public Leitura {
            Objects.requireNonNull(escopo);
            superficies = java.util.Set.copyOf(superficies);
            concessoes = java.util.List.copyOf(concessoes);
            if (new HashSet<>(concessoes).size() != concessoes.size()) {
                throw new IllegalArgumentException("Concessao de acesso duplicada.");
            }
        }
    }

    public record Concessao(long usuario, long organizacao, long perfil, long permissao, String chave,
            Superficie superficie, Abrangencia concedida, Abrangencia efetiva) {
        public Concessao {
            if (usuario <= 0 || organizacao <= 0 || perfil <= 0 || permissao <= 0
                    || superficie == null || chave == null || !chave.matches("[A-Z][A-Z0-9_]{0,127}")
                    || !naOrganizacao(concedida, organizacao) || !naOrganizacao(efetiva, organizacao)) {
                throw new IllegalArgumentException("Concessao de acesso invalida.");
            }
        }

        private static boolean naOrganizacao(Abrangencia abrangencia, long organizacao) {
            return abrangencia != null && (abrangencia.tipo() != Tipo.ORGANIZACAO || abrangencia.alvo() == organizacao);
        }
    }

    public record Abrangencia(Tipo tipo, long alvo) {
        public Abrangencia {
            Objects.requireNonNull(tipo);
            if (alvo <= 0) {
                throw new IllegalArgumentException("Abrangencia invalida.");
            }
        }
    }

    public enum Superficie { ORGANIZACAO, RECURSO }

    public enum Tipo {
        ORGANIZACAO, EMPRESA, ESTABELECIMENTO
    }
}
