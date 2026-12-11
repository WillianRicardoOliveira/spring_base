package com.empresa.erp.domain.plataforma.usuario.repository;

import java.util.Optional;

import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.domain.usuario.model.UsuarioModel;

/**
 * Consulta e persiste a identidade dos usuários no banco central da plataforma.
 */
public interface UsuarioPlataformaRepository
        extends Repository<UsuarioModel, Long> {

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true)
    long count();

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true)
    Optional<UsuarioModel> findByEmailIgnoreCase(String email);

    @Transactional(transactionManager = "plataformaTransactionManager")
    <S extends UsuarioModel> S save(S usuario);
}
