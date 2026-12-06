package com.empresa.erp.domain.plataforma.acesso.usuarioSessao.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.domain.acesso.usuarioSessao.model.UsuarioSessaoModel;
import com.empresa.erp.domain.base.model.StatusEnum;

import jakarta.persistence.LockModeType;

/**
 * Persiste e consulta sessões no banco central da plataforma.
 */
public interface UsuarioSessaoPlataformaRepository
        extends Repository<UsuarioSessaoModel, Long> {

    @Transactional(transactionManager = "plataformaTransactionManager")
    <S extends UsuarioSessaoModel> S save(S sessao);

    /**
     * Bloqueia a sessão até o término da transação central que efetua
     * a rotação do refresh token ou a revogação.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Transactional(
            transactionManager = "plataformaTransactionManager",
            propagation = Propagation.MANDATORY
    )
    Optional<UsuarioSessaoModel> findByRefreshTokenHashAndStatus(
            String refreshTokenHash,
            StatusEnum status
    );

    @Transactional(
            transactionManager = "plataformaTransactionManager",
            propagation = Propagation.MANDATORY
    )
    List<UsuarioSessaoModel> findAllByUsuario_IdAndStatus(
            Long idUsuario,
            StatusEnum status
    );

    @Transactional(
            transactionManager = "plataformaTransactionManager",
            propagation = Propagation.MANDATORY
    )
    List<UsuarioSessaoModel> findAllByExpiraEmBeforeAndStatus(
            LocalDateTime limite,
            StatusEnum status
    );

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true)
    boolean existsByAccessTokenJtiAndStatus(String accessTokenJti, StatusEnum status);
}
