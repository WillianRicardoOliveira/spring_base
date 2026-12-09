package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ReativacaoTenantService {

    private final ReativacaoTenantCatalogo catalogo;
    private final ObjectProvider<AberturaEmissaoReativacaoPort> abertura;

    ReativacaoTenantService(ReativacaoTenantCatalogo catalogo, ObjectProvider<AberturaEmissaoReativacaoPort> abertura) {
        this.catalogo = catalogo;
        this.abertura = abertura;
    }

    public Resultado reativar(long tenant, long revisao) {
        if (tenant <= 0 || revisao <= 0 || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            return Resultado.INELEGIVEL;
        }
        var intencao = catalogo.admitir(tenant, revisao);
        if (intencao == null) {
            return catalogo.jaConcluida(tenant, revisao) ? Resultado.REATIVADO : Resultado.INELEGIVEL;
        }
        var porta = abertura.getIfAvailable();
        if (porta == null || !porta.confirmarProntidaoEAbrir(intencao)) {
            return Resultado.PENDENTE;
        }
        return catalogo.concluir(intencao) ? Resultado.REATIVADO : Resultado.PENDENTE;
    }

    public enum Resultado {
        INELEGIVEL, PENDENTE, REATIVADO
    }
}
