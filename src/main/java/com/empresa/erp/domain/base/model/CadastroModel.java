package com.empresa.erp.domain.base.model;

import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;

/**
 * Compartilha situação e operações de cadastros com auditoria.
 *
 * <p>Permissões, transições permitidas e impedimentos são
 * validados pelo serviço antes de executar as operações.</p>
 */
@Getter
@MappedSuperclass
public abstract class CadastroModel extends AuditoriaModel {

    /**
     * Situação do cadastro, inicialmente ATIVO.
     *
     * <p>Persistida pela posição no enum: ATIVO = 0, INATIVO = 1
     * e REMOVIDO = 2. Não reordenar esses valores em StatusEnum,
     * pois isso altera a interpretação dos dados existentes.</p>
     */
    @Enumerated(EnumType.ORDINAL)
    @Column(nullable = false)
    private StatusEnum status = StatusEnum.ATIVO;

    /**
     * Inativa o cadastro após as validações do serviço.
     */
    public void inativar() {
        this.status = StatusEnum.INATIVO;
    }

    /**
     * Reativa o cadastro após as validações do serviço.
     */
    public void reativar() {
        this.status = StatusEnum.ATIVO;
    }

    /**
     * Remove logicamente o cadastro, registrando a auditoria.
     *
     * @param idUsuario - Identificador do usuário responsável pela remoção.
     */
    public void remover(Long idUsuario) {
        this.status = StatusEnum.REMOVIDO;
        this.registrarRemocao(idUsuario);
    }

}
