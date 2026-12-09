package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.List;

/** Integração confiável de infraestrutura, chamada fora de transação central. */
public interface EvidenciaEncerramentoTenantPort {

    /**
     * Confirma propriedade e identidade do destino, bloqueio empresarial na geração indicada,
     * drenagem de todas as instâncias, inventário completo e estado de cada recurso.
     * Confirmações vinculam-se ao alvo exato. A implementação deve rejeitar prova ausente,
     * obsoleta ou não verificável e preservar identidades de retenção e recuperação.
     */
    Evidencia verificar(Alvo alvo);

    record Alvo(long operacao, long tenant, long localizacao, long revisaoCatalogo,
            long revisaoOperacao, long geracao, long revisaoLocalizacao, long revisaoServidor) {
    }

    record Evidencia(Alvo alvo, boolean inventarioCompleto, boolean emissaoBloqueada,
            boolean drenagemConfirmada, List<Recurso> recursos) {
        public Evidencia {
            recursos = List.copyOf(recursos);
        }
    }

    /** Referência opaca e resumo hexadecimal do recibo autenticado, sem segredos. */
    record Recurso(Tipo tipo, String referencia, Situacao situacao, String recibo) {
        public Recurso {
            if (tipo == null || situacao == null || referencia == null
                    || !referencia.matches("[A-Za-z0-9._:-]{1,128}")
                    || (situacao.confirmada() ? recibo == null || !recibo.matches("[0-9a-f]{64}") : recibo != null)) {
                throw new IllegalArgumentException("Evidencia de recurso invalida.");
            }
        }
    }

    enum Tipo { INTEGRACAO, CREDENCIAL }

    enum Situacao {
        PENDENTE, INDETERMINADO, RETIRADO, PRESERVADO;

        boolean confirmada() {
            return this == RETIRADO || this == PRESERVADO;
        }
    }
}
