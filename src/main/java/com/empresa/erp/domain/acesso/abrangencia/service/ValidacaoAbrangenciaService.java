package com.empresa.erp.domain.acesso.abrangencia.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

import lombok.RequiredArgsConstructor;

/**
 * Valida uma abrangência dentro do contexto organizacional
 * previamente estabelecido para a requisição.
 *
 * Não concede permissões e não substitui a validação
 * do acesso operacional do usuário.
 */
@Service
@org.springframework.beans.factory.annotation.Qualifier("tenantTransactionManager")
@RequiredArgsConstructor
public class ValidacaoAbrangenciaService {

    private final ContextoOrganizacao contextoOrganizacao;

    private final RegistroTratadoresAbrangencia registroTratadores;

    @Transactional(readOnly = true)
    public void validarAlvoNoContexto(
            ReferenciaAbrangencia referencia
    ) {
        if (referencia == null) {
            throw new ValidacaoException(
                    "Referencia de abrangencia obrigatoria."
            );
        }

        Long idOrganizacao =
                contextoOrganizacao.getIdOrganizacao();

        if (!idOrganizacao.equals(
                referencia.idOrganizacao()
        )) {
            throw new AccessDeniedException(
                    "Acesso negado."
            );
        }

        registroTratadores.validarAlvo(referencia);
    }
}