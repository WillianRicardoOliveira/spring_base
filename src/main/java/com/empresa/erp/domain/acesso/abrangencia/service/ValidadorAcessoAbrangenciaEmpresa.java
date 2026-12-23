package com.empresa.erp.domain.acesso.abrangencia.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.validacao.service.AcessoOperacionalService;

import lombok.RequiredArgsConstructor;

/**
 * Verifica o acesso do usuário autenticado à empresa.
 *
 * Não verifica permissões de ações.
 */
@Service
@RequiredArgsConstructor
public class ValidadorAcessoAbrangenciaEmpresa
        implements ValidadorAcessoOperacionalAbrangencia {

    private static final String TIPO = "EMPRESA";

    private final ValidacaoAbrangenciaService validacaoAbrangenciaService;

    private final AcessoOperacionalService acessoOperacionalService;

    @Override
    public String tipo() {
        return TIPO;
    }

    @Override
    @Transactional(
            transactionManager = "tenantTransactionManager",
            readOnly = true
    )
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

        acessoOperacionalService
                .validarEmpresa(referencia.idAlvo());
    }
}