package com.empresa.erp.domain.plataforma.tenant.provisionamento;

import com.empresa.erp.domain.plataforma.tenant.repository.AtivacaoTenantPlataformaRepository.Candidata;

/** Revalidação de prontidão sem mutações empresariais e fora da transação de ativação. */
public interface ValidacaoAtivacaoTenantPort {
    boolean confirmar(Candidata candidata);
}
