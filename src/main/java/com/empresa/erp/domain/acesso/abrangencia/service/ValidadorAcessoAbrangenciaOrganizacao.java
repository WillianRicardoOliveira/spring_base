package com.empresa.erp.domain.acesso.abrangencia.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.repository.UsuarioOrganizacaoRepository;
import com.empresa.erp.domain.base.model.StatusEnum;

import lombok.RequiredArgsConstructor;

/**
 * Verifica o acesso do usuário autenticado à organização.
 *
 * Não verifica permissões de ações.
 */
@Service
@RequiredArgsConstructor
public class ValidadorAcessoAbrangenciaOrganizacao
        implements ValidadorAcessoOperacionalAbrangencia {

    private static final String TIPO = "ORGANIZACAO";

    private final UsuarioLogadoService usuarioLogadoService;

    private final ValidacaoAbrangenciaService validacaoAbrangenciaService;

    private final UsuarioOrganizacaoRepository usuarioOrganizacaoRepository;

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

        Long idUsuario = usuarioLogadoService.getId();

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
                        new AccessDeniedException(
                                "Acesso negado."
                        )
                );
    }
}
