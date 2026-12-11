package com.empresa.erp.core.tenant.conexao;

/** Implementado pelo conector do serviço gerenciado, autenticado por identidade de workload. */
@FunctionalInterface
public interface FonteCredenciaisTenantGerenciadasPort {

    ResolvedorCredencialBancoTenantPort obter(Escopo escopo);

    enum Escopo {
        RUNTIME, OBSERVACAO, REVOGACAO, REATIVACAO, CRIACAO, MIGRACAO, REGISTRO_CONVITE, FLUXO_CONVITE,
        ADMINISTRACAO, RESTAURACAO
    }
}
