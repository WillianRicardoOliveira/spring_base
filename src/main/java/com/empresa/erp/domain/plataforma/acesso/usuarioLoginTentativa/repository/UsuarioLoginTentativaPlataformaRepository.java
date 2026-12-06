package com.empresa.erp.domain.plataforma.acesso.usuarioLoginTentativa.repository;

import java.util.Optional;

import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.domain.acesso.usuarioLoginTentativa.model.UsuarioLoginTentativaModel;
import com.empresa.erp.domain.base.model.StatusEnum;

/**
 * Consulta o contador de tentativas exclusivamente na persistência central.
 */
public interface UsuarioLoginTentativaPlataformaRepository
        extends Repository<UsuarioLoginTentativaModel, Long> {

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true)
    Optional<UsuarioLoginTentativaModel> findByEmailIgnoreCaseAndStatus(String email, StatusEnum status);
}
