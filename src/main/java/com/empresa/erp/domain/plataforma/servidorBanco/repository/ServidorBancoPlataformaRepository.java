package com.empresa.erp.domain.plataforma.servidorBanco.repository;

import java.util.Optional;

import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.estado.EstadoServidorBanco;
import com.empresa.erp.domain.plataforma.servidorBanco.model.ServidorBancoModel;

/**
 * Acessa os servidores de banco no catálogo central da plataforma.
 *
 * <p>O estado administrativo não confirma a disponibilidade ou a saúde técnica do servidor.</p>
 */
public interface ServidorBancoPlataformaRepository extends Repository<ServidorBancoModel, Long> {

    /** Grava o servidor dentro da transacao central do cadastro. */
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    <S extends ServidorBancoModel> S save(S servidor);

    /**
     * Localiza o servidor pelo identificador e estado informado.
     *
     * @param id - Identificador interno do servidor.
     * @param estadoServidor - Estado administrativo esperado.
     * @return Servidor encontrado ou {@code Optional} vazio.
     */
    Optional<ServidorBancoModel> findByIdAndEstadoServidor(Long id, EstadoServidorBanco estadoServidor);
    
}