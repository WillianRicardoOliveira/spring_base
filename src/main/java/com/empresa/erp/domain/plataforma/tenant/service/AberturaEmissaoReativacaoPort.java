package com.empresa.erp.domain.plataforma.tenant.service;

/** Só confirma após revalidar a prontidão e abrir, com commit, a geração exata. */
@FunctionalInterface
public interface AberturaEmissaoReativacaoPort {
    boolean confirmarProntidaoEAbrir(ReativacaoTenantCatalogo.Intencao intencao);
}
