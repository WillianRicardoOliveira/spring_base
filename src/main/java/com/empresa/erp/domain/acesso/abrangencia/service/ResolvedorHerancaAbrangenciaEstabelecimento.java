package com.empresa.erp.domain.acesso.abrangencia.service;

import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;

import lombok.RequiredArgsConstructor;

/**
 * Resolve as abrangências de concessão aplicáveis
 * a um recurso de estabelecimento.
 *
 * Não concede acesso nem verifica permissões de ações.
 */
@Service
@RequiredArgsConstructor
public class ResolvedorHerancaAbrangenciaEstabelecimento
        implements ResolvedorHerancaAbrangencia {

    private static final String TIPO = "ESTABELECIMENTO";

    private static final String TIPO_EMPRESA = "EMPRESA";

    private static final String TIPO_ORGANIZACAO = "ORGANIZACAO";

    private final ValidacaoAbrangenciaService validacaoAbrangenciaService;

    private final EstabelecimentoRepository estabelecimentoRepository;

    @Override
    public String tipo() {
        return TIPO;
    }

    @Override
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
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

        var estabelecimento = estabelecimentoRepository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        recurso.idAlvo(),
                        recurso.idOrganizacao(),
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Alvo da abrangencia indisponivel."
                        )
                );

        var empresa = new ReferenciaAbrangencia(
                recurso.idOrganizacao(),
                TIPO_EMPRESA,
                estabelecimento.getEmpresa().getId()
        );

        var organizacao = new ReferenciaAbrangencia(
                recurso.idOrganizacao(),
                TIPO_ORGANIZACAO,
                recurso.idOrganizacao()
        );

        return Set.of(recurso, empresa, organizacao);
    }
}