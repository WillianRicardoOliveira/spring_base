package com.empresa.erp.domain.acesso.abrangencia.service;

import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

import lombok.RequiredArgsConstructor;

/**
 * Resolve as abrangências de concessão aplicáveis
 * a um recurso organizacional.
 *
 * Não concede acesso nem verifica permissões de ações.
 */
@Service
@RequiredArgsConstructor
public class ResolvedorHerancaAbrangenciaOrganizacao
        implements ResolvedorHerancaAbrangencia {

    private static final String TIPO = "ORGANIZACAO";

    private final ValidacaoAbrangenciaService validacaoAbrangenciaService;

    @Override
    public String tipo() {
        return TIPO;
    }

    @Override
    @Transactional(
            transactionManager = "tenantTransactionManager",
            readOnly = true
    )
    public Set<ReferenciaAbrangencia> resolver(
            ReferenciaAbrangencia recurso
    ) {
        if (recurso == null
                || !TIPO.equals(recurso.tipo())) {
            throw new ValidacaoException(
                    "Referencia de abrangencia invalida."
            );
        }

        validacaoAbrangenciaService
                .validarAlvoNoContexto(recurso);

        return Set.of(recurso);
    }
}