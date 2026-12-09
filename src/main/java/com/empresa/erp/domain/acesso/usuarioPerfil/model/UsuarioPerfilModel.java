package com.empresa.erp.domain.acesso.usuarioPerfil.model;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.perfil.model.PerfilModel;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.model.UsuarioOrganizacaoModel;
import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.base.model.StatusEnum;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Table(name = "usuario_perfil")
@Entity(name = "UsuarioPerfilModel")
@Getter
@NoArgsConstructor
@EqualsAndHashCode(
        of = "id",
        callSuper = false
)
public class UsuarioPerfilModel extends AuditoriaModel {

    private static final String ABRANGENCIA_ORGANIZACAO =
            "ORGANIZACAO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(
            fetch = FetchType.LAZY,
            optional = false
    )
    @JoinColumn(
            name = "id_usuario_organizacao",
            nullable = false
    )
    private UsuarioOrganizacaoModel usuarioOrganizacao;

    @ManyToOne(
            fetch = FetchType.LAZY,
            optional = false
    )
    @JoinColumn(
            name = "id_perfil",
            nullable = false
    )
    private PerfilModel perfil;

    @Column(
            name = "tipo_abrangencia",
            nullable = false,
            length = 50
    )
    private String tipoAbrangencia;

    @Column(
            name = "id_alvo_abrangencia",
            nullable = false
    )
    private Long idAlvoAbrangencia;

    @Enumerated(EnumType.ORDINAL)
    @Column(nullable = false)
    private StatusEnum status;

    @jakarta.persistence.Transient
    private Long revisaoSeguranca;

    @org.hibernate.annotations.Generated(event = {org.hibernate.generator.EventType.INSERT,
            org.hibernate.generator.EventType.UPDATE})
    public Long getRevisaoSeguranca() {
        return revisaoSeguranca;
    }

    protected void setRevisaoSeguranca(Long revisaoSeguranca) {
        this.revisaoSeguranca = revisaoSeguranca;
    }



    /**
     * Preserva o comportamento organizacional das criações
     * existentes, incluindo o provisionamento do administrador.
     */
    public UsuarioPerfilModel(
            UsuarioOrganizacaoModel usuarioOrganizacao,
            PerfilModel perfil
    ) {
        this(
                usuarioOrganizacao,
                perfil,
                criarReferenciaOrganizacional(
                        usuarioOrganizacao,
                        perfil
                )
        );
    }

    /**
     * Cria uma atribuição com abrangência explícita.
     *
     * Valida a coerência organizacional dos dados.
     * O serviço chamador deve validar o tipo suportado,
     * a existência do alvo, a compatibilidade do perfil,
     * a autorização e os acessos operacionais necessários.
     */
    public UsuarioPerfilModel(
            UsuarioOrganizacaoModel usuarioOrganizacao,
            PerfilModel perfil,
            ReferenciaAbrangencia abrangencia
    ) {
        Long idOrganizacao =
                validarOrganizacaoDosVinculos(
                        usuarioOrganizacao,
                        perfil
                );

        if (abrangencia == null) {
            throw new ValidacaoException(
                    "Referencia de abrangencia obrigatoria."
            );
        }

        if (!idOrganizacao.equals(
                abrangencia.idOrganizacao()
        )) {
            throw new ValidacaoException(
                    "A abrangencia deve pertencer "
                            + "a organizacao do usuario e do perfil."
            );
        }

        boolean organizacional =
                ABRANGENCIA_ORGANIZACAO.equals(
                        abrangencia.tipo()
                );

        if (organizacional
                && !idOrganizacao.equals(
                        abrangencia.idAlvo()
                )) {
            throw new ValidacaoException(
                    "O alvo da abrangencia organizacional "
                            + "deve ser a propria organizacao."
            );
        }

        if (perfil.isAdministradorSistema()
                && !organizacional) {
            throw new ValidacaoException(
                    "O perfil administrador do sistema exige "
                            + "abrangencia organizacional."
            );
        }

        this.usuarioOrganizacao = usuarioOrganizacao;
        this.perfil = perfil;
        this.tipoAbrangencia = abrangencia.tipo();
        this.idAlvoAbrangencia = abrangencia.idAlvo();
        this.status = StatusEnum.ATIVO;
    }

    public void remover(Long idUsuario) {
        this.status = StatusEnum.REMOVIDO;
        registrarRemocao(idUsuario);
    }

    private static ReferenciaAbrangencia
            criarReferenciaOrganizacional(
                    UsuarioOrganizacaoModel usuarioOrganizacao,
                    PerfilModel perfil
            ) {
        Long idOrganizacao =
                validarOrganizacaoDosVinculos(
                        usuarioOrganizacao,
                        perfil
                );

        return new ReferenciaAbrangencia(
                idOrganizacao,
                ABRANGENCIA_ORGANIZACAO,
                idOrganizacao
        );
    }

    private static Long validarOrganizacaoDosVinculos(
            UsuarioOrganizacaoModel usuarioOrganizacao,
            PerfilModel perfil
    ) {
        if (usuarioOrganizacao == null
                || usuarioOrganizacao.getOrganizacao() == null
                || perfil == null
                || perfil.getOrganizacao() == null) {
            throw new ValidacaoException(
                    "Vinculos organizacionais invalidos."
            );
        }

        Long idOrganizacao =
                usuarioOrganizacao.getOrganizacao().getId();

        if (idOrganizacao == null
                || idOrganizacao <= 0
                || !idOrganizacao.equals(
                        perfil.getOrganizacao().getId()
                )) {
            throw new ValidacaoException(
                    "Usuario e perfil devem pertencer "
                            + "a mesma organizacao."
            );
        }

        return idOrganizacao;
    }
}