package com.empresa.erp.domain.usuario.model;

import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Table(name = "usuario")
@Entity(name = "UsuarioModel")
@Getter
@NoArgsConstructor
@EqualsAndHashCode(of = "id", callSuper = false)
public class UsuarioModel extends AuditoriaModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String email;

    private String senha;

    @Enumerated(EnumType.ORDINAL)
    private StatusEnum status;

    @jakarta.persistence.Transient
    private Long revisaoCredencial;

    @org.hibernate.annotations.Generated(event = {org.hibernate.generator.EventType.INSERT,
            org.hibernate.generator.EventType.UPDATE})
    public Long getRevisaoCredencial() {
        return revisaoCredencial;
    }

    protected void setRevisaoCredencial(Long revisaoCredencial) {
        this.revisaoCredencial = revisaoCredencial;
    }

    public UsuarioModel(Long id, String email, String senha, StatusEnum status) {
        this.id = id;
        this.email = email;
        this.senha = senha;
        this.status = status;
    }

    public UsuarioModel(
            UsuarioRecord dados,
            String senhaCriptografada
    ) {
        this.email =
                normalizarEmail(dados.email());

        this.senha =
                senhaCriptografada;

        this.status =
                StatusEnum.ATIVO;
    }

    public void inativar() {
        this.status =
                StatusEnum.INATIVO;
    }

    public void remover(
            Long idUsuario
    ) {
        this.status =
                StatusEnum.REMOVIDO;

        registrarRemocao(idUsuario);
    }

    private String normalizarEmail(
            String email
    ) {
        return email == null
                ? null
                : email
                        .trim()
                        .toLowerCase();
    }

    public boolean isEnabled() {
        return StatusEnum.ATIVO
                .equals(this.status);
    }
}