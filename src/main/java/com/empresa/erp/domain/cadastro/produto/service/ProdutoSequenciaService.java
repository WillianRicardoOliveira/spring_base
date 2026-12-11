package com.empresa.erp.domain.cadastro.produto.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoSequenciaRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ProdutoSequenciaService {

    private final ProdutoSequenciaRepository repository;

    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.MANDATORY)
    public Long gerar(Long idOrganizacao) {
        repository.inicializar(idOrganizacao);
        var sequencia = repository.buscarParaAtualizacao(idOrganizacao)
                .orElseThrow(() -> new ValidacaoException("Sequencia de produtos nao encontrada."));
        return sequencia.proximoCodigo();
    }
}
