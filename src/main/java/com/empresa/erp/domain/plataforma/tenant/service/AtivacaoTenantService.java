package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.empresa.erp.domain.plataforma.tenant.provisionamento.ValidacaoAtivacaoTenantPort;
import com.empresa.erp.domain.plataforma.tenant.repository.AtivacaoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.repository.AtivacaoTenantPlataformaRepository.Resultado;

/** Entrada autorizada para a ativação inicial. Não integra o coordenador de provisionamento. */
@Service
public class AtivacaoTenantService {

    private final AutorizacaoAtivacaoTenant autorizacao;
    private final AtivacaoTenantPlataformaRepository catalogo;
    private final ObjectProvider<ValidacaoAtivacaoTenantPort> validadores;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant guarda;

    AtivacaoTenantService(AutorizacaoAtivacaoTenant autorizacao,
            AtivacaoTenantPlataformaRepository catalogo, ObjectProvider<ValidacaoAtivacaoTenantPort> validadores) {
        this.autorizacao = autorizacao;
        this.catalogo = catalogo;
        this.validadores = validadores;
    }

    public Resultado ativar(long tenantId, long operacaoId) {
        long solicitante = autorizacao.exigirSolicitante();
        if (tenantId <= 0 || operacaoId <= 0 || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            return Resultado.INELEGIVEL;
        }
        var candidata = catalogo.pesquisar(tenantId, operacaoId, solicitante);
        if (candidata == null) {
            return catalogo.jaAtivada(tenantId, operacaoId, solicitante)
                    ? Resultado.JA_ATIVADA : Resultado.INELEGIVEL;
        }
        var validador = validadores.getIfAvailable();
        if (validador == null || (guarda != null && !catalogo.reservarAtivacao(candidata, solicitante))
                || !validador.confirmar(candidata)) {
            return Resultado.PRONTIDAO_INCONCLUSIVA;
        }
        return catalogo.confirmar(candidata, solicitante);
    }
}
