package com.empresa.erp.domain.acesso.abrangencia.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

import lombok.RequiredArgsConstructor;

/**
 * Valida o alvo de uma abrangência de estabelecimento.
 *
 * Não concede permissões nem valida o vínculo do usuário.
 */
@Service
@org.springframework.beans.factory.annotation.Qualifier("tenantTransactionManager")
@RequiredArgsConstructor
public class TratadorAbrangenciaEstabelecimento
        implements TratadorAbrangencia {

    private static final String TIPO = "ESTABELECIMENTO";

    private final OrganizacaoRepository organizacaoRepository;

    private final EstabelecimentoRepository estabelecimentoRepository;

    @Override
    public String tipo() {
        return TIPO;
    }

    @Override
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public void validarAlvo(
            ReferenciaAbrangencia referencia
    ) {
        if (referencia == null
                || !TIPO.equals(referencia.tipo())) {
            throw new ValidacaoException(
                    "Referencia de abrangencia invalida."
            );
        }

        boolean organizacaoAtiva =
                organizacaoRepository.existsByIdAndStatus(
                        referencia.idOrganizacao(),
                        StatusEnum.ATIVO
                );

        if (!organizacaoAtiva) {
            throw alvoIndisponivel();
        }

        var estabelecimento = estabelecimentoRepository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        referencia.idAlvo(),
                        referencia.idOrganizacao(),
                        StatusEnum.ATIVO
                )
                .orElseThrow(this::alvoIndisponivel);

        if (estabelecimento.getEmpresa().getStatus()
                != StatusEnum.ATIVO) {
            throw alvoIndisponivel();
        }
    }

    private ValidacaoException alvoIndisponivel() {
        return new ValidacaoException(
                "Alvo da abrangencia indisponivel."
        );
    }
}