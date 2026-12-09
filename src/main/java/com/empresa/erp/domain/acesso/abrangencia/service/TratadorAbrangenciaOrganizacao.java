package com.empresa.erp.domain.acesso.abrangencia.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

import lombok.RequiredArgsConstructor;

/**
 * Valida o alvo de uma abrangência organizacional.
 *
 * Não concede permissões nem valida o vínculo do usuário.
 */
@Service
@org.springframework.beans.factory.annotation.Qualifier("tenantTransactionManager")
@RequiredArgsConstructor
public class TratadorAbrangenciaOrganizacao
        implements TratadorAbrangencia {

    private static final String TIPO = "ORGANIZACAO";

    private final OrganizacaoRepository organizacaoRepository;

    @Override
    public String tipo() {
        return TIPO;
    }

    @Override
    @Transactional(readOnly = true)
    public void validarAlvo(
            ReferenciaAbrangencia referencia
    ) {
        if (referencia == null
                || !TIPO.equals(referencia.tipo())) {
            throw new ValidacaoException(
                    "Referencia de abrangencia invalida."
            );
        }

        if (!referencia.idOrganizacao().equals(
                referencia.idAlvo()
        )) {
            throw new ValidacaoException(
                    "Alvo da abrangencia indisponivel."
            );
        }

        boolean organizacaoAtiva =
                organizacaoRepository.existsByIdAndStatus(
                        referencia.idOrganizacao(),
                        StatusEnum.ATIVO
                );

        if (!organizacaoAtiva) {
            throw new ValidacaoException(
                    "Alvo da abrangencia indisponivel."
            );
        }
    }
}