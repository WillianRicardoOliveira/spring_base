package com.empresa.erp.domain.acesso.abrangencia.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.repository.UsuarioOrganizacaoRepository;
import com.empresa.erp.domain.base.model.StatusEnum;

import lombok.RequiredArgsConstructor;

/**
 * Valida o vínculo ativo do destinatário com a organização.
 *
 * Não autoriza o solicitante a atribuir perfis.
 * Não verifica a compatibilidade das permissões do perfil.
 */
@Service
@org.springframework.beans.factory.annotation.Qualifier("tenantTransactionManager")
@RequiredArgsConstructor
public class ValidadorDestinatarioAbrangenciaOrganizacao
        implements ValidadorDestinatarioAbrangencia {

    private static final String TIPO = "ORGANIZACAO";

    private final ValidacaoAbrangenciaService
            validacaoAbrangenciaService;

    private final UsuarioOrganizacaoRepository
            usuarioOrganizacaoRepository;

    @Override
    public String tipo() {
        return TIPO;
    }

    @Override
    @Transactional(readOnly = true)
    public void validarDestinatario(
            Long idUsuario,
            ReferenciaAbrangencia referencia
    ) {
        if (idUsuario == null || idUsuario <= 0) {
            throw new ValidacaoException(
                    "Usuario destinatario invalido."
            );
        }

        if (referencia == null
                || !TIPO.equals(referencia.tipo())) {
            throw new ValidacaoException(
                    "Referencia de abrangencia invalida."
            );
        }

        validacaoAbrangenciaService
                .validarAlvoNoContexto(referencia);

        usuarioOrganizacaoRepository
                .findByUsuarioIdAndOrganizacaoIdAndStatusAndUsuarioStatus(
                        idUsuario,
                        referencia.idOrganizacao(),
                        StatusEnum.ATIVO,
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Usuario destinatario sem vinculo "
                                        + "ativo na organizacao "
                                        + "ou com cadastro inativo."
                        )
                );
    }
}