package com.empresa.erp.domain.cadastro.unidademedida.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;
import com.empresa.erp.domain.cadastro.unidademedida.record.ListaUnidadeMedidaRecord;
import com.empresa.erp.domain.cadastro.unidademedida.repository.UnidadeMedidaRepository;

import lombok.RequiredArgsConstructor;

/**
 * Consulta e valida Unidades de Medida para novas associações,
 * restringindo o acesso à organização atual e à situação ATIVO.
 */
@Service
@RequiredArgsConstructor
public class UnidadeMedidaService {

    private final UnidadeMedidaRepository repository;
    private final ContextoOrganizacao contextoOrganizacao;

    /**
     * Obtém uma unidade ATIVA da organização atual sem criar ou alterar registros.
     *
     * <p>A indisponibilidade é informada sem revelar se a unidade pertence
     * a outra organização.</p>
     *
     * @param id identificador da Unidade de Medida
     * @return unidade elegível para associação
     * @throws ValidacaoException se o identificador for ausente ou inválido,
     *         o contexto organizacional não estiver definido ou a unidade
     *         não estiver disponível na organização atual
     */
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public UnidadeMedidaModel buscarParaAssociacao(Long id) {
        if (id == null || id <= 0) {
            throw new ValidacaoException("Unidade de Medida obrigatoria ou identificador invalido.");
        }

        return repository.findByIdAndOrganizacaoIdAndStatus(
                id, contextoOrganizacao.getIdOrganizacao(), StatusEnum.ATIVO)
                .orElseThrow(() -> new ValidacaoException("Unidade de Medida indisponivel para associacao."));
    }

    /**
     * Lista as Unidades de Medida ATIVAS da organização atual.
     *
     * @return unidades disponíveis, ordenadas por código
     */
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public List<ListaUnidadeMedidaRecord> listar() {
        return repository.findAllByOrganizacaoIdAndStatusOrderByCodigoAsc(
                contextoOrganizacao.getIdOrganizacao(), StatusEnum.ATIVO)
                .stream()
                .map(ListaUnidadeMedidaRecord::new)
                .toList();
    }
}
