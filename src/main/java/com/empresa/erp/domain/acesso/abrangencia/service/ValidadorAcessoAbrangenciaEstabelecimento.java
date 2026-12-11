package com.empresa.erp.domain.acesso.abrangencia.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.validacao.service.AcessoOperacionalService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;

import lombok.RequiredArgsConstructor;

/**
 * Verifica o acesso do usuário autenticado ao estabelecimento.
 *
 * Não verifica permissões de ações.
 */
@Service
@RequiredArgsConstructor
public class ValidadorAcessoAbrangenciaEstabelecimento
        implements ValidadorAcessoOperacionalAbrangencia {

    private static final String TIPO = "ESTABELECIMENTO";

    private final ValidacaoAbrangenciaService validacaoAbrangenciaService;

    private final AcessoOperacionalService acessoOperacionalService;

    private final EstabelecimentoRepository estabelecimentoRepository;

    @Override
    public String tipo() {
        return TIPO;
    }

    @Override
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public void validarAcesso(
            ReferenciaAbrangencia referencia
    ) {
        if (referencia == null
                || !TIPO.equals(referencia.tipo())) {
            throw new ValidacaoException(
                    "Referencia de abrangencia invalida."
            );
        }

        validacaoAbrangenciaService
                .validarAlvoNoContexto(referencia);

        var estabelecimento = estabelecimentoRepository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        referencia.idAlvo(),
                        referencia.idOrganizacao(),
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Alvo da abrangencia indisponivel."
                        )
                );

        acessoOperacionalService.validarEstabelecimento(
                estabelecimento.getEmpresa().getId(),
                estabelecimento.getId()
        );
    }
}