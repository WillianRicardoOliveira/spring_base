package com.empresa.erp.domain.configuracao.pais.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.pais.record.ListaPaisRecord;
import com.empresa.erp.domain.configuracao.pais.repository.PaisRepository;
import com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.repository.PaisTipoDocumentoFiscalRepository;
import com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.record.ListaTipoDocumentoFiscalRecord;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PaisService {

    private final PaisRepository repository;
    private final PaisTipoDocumentoFiscalRepository
            paisTipoDocumentoFiscalRepository;

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public List<ListaPaisRecord> listar() {
        return repository
                .findAllByStatusOrderByNomeAsc(
                        StatusEnum.ATIVO
                )
                .stream()
                .map(ListaPaisRecord::new)
                .toList();
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public List<ListaTipoDocumentoFiscalRecord>
            listarTiposDocumentoFiscal(
                    String codigoPais
            ) {

        String pais = normalizarCodigoPais(codigoPais);

        validarPaisAtivo(pais);

        return paisTipoDocumentoFiscalRepository
                .listarPorPaisEStatus(
                        pais,
                        StatusEnum.ATIVO
                );
    }

    private void validarPaisAtivo(
            String pais
    ) {
        if (!repository.existsByCodigoAndStatus(
                pais,
                StatusEnum.ATIVO
        )) {
            throw new ValidacaoException(
                    "Pais nao encontrado ou inativo."
            );
        }
    }

    private String normalizarCodigoPais(
            String codigoPais
    ) {
        return codigoPais == null
                ? null
                : codigoPais.trim().toUpperCase();
    }
}