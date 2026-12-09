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
 * Valida o acesso operacional do destinatário
 * ao estabelecimento.
 *
 * Não autoriza o solicitante a atribuir perfis.
 * Não verifica a compatibilidade das permissões do perfil.
 */
@Service
@org.springframework.beans.factory.annotation.Qualifier("tenantTransactionManager")
@RequiredArgsConstructor
public class ValidadorDestinatarioAbrangenciaEstabelecimento
        implements ValidadorDestinatarioAbrangencia {

    private static final String TIPO = "ESTABELECIMENTO";

    private final ValidacaoAbrangenciaService
            validacaoAbrangenciaService;

    private final AcessoOperacionalService
            acessoOperacionalService;

    private final EstabelecimentoRepository
            estabelecimentoRepository;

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

        acessoOperacionalService
                .validarEstabelecimentoParaUsuario(
                        idUsuario,
                        estabelecimento.getEmpresa().getId(),
                        estabelecimento.getId()
                );
    }
}