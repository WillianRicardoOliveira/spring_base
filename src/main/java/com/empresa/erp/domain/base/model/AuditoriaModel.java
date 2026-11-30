package com.empresa.erp.domain.base.model;

import java.time.LocalDateTime;

import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;

/**
 * Compartilha os dados de auditoria das entidades.
 *
 * <p>Criação e atualização são registradas pelo Spring Data JPA.
 * Os dados de remoção são preenchidos explicitamente.</p>
 */
@Getter
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class AuditoriaModel {

    @CreatedDate
    private LocalDateTime criadoEm;

    @CreatedBy
    private Long criadoPor;

    @LastModifiedDate
    private LocalDateTime atualizadoEm;

    @LastModifiedBy
    private Long atualizadoPor;

    private LocalDateTime removidoEm;

    private Long removidoPor;

    /**
     * Registra a data e o responsável pela remoção, sem alterar a situação.
     *
     * @param usuario - Identificador do usuário responsável pela remoção.
     */
    protected void registrarRemocao(Long usuario) {
        this.removidoEm = LocalDateTime.now();
        this.removidoPor = usuario;
    }

    /**
     * Limpa a data e o responsável pela remoção, sem alterar a situação.
     */
    protected void limparRemocao() {
        this.removidoEm = null;
        this.removidoPor = null;
    }
    
}
