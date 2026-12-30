package com.empresa.erp.domain.acesso.usuarioSessao.model;

import java.time.LocalDateTime;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;
import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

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
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "usuario_sessao")
@Getter
@NoArgsConstructor
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@EqualsAndHashCode(of = "id", callSuper = false)
public class UsuarioSessaoModel extends AuditoriaModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_usuario", nullable = false)
    private UsuarioModel usuario;

    @Column(name = "id_vinculo_externo", updatable = false)
    private Long idVinculoExterno;

    @Column(name = "refresh_token_hash", nullable = false)
    private String refreshTokenHash;

    @Getter(AccessLevel.NONE)
    @org.hibernate.annotations.JdbcTypeCode(java.sql.Types.BINARY)
    @Column(name = "revogacao_token_hash", length = 32, updatable = false)
    private byte[] revogacaoTokenHash;

    public void vincularRevogacao(byte[] hash) {
        if (id != null || revogacaoTokenHash != null || hash == null || hash.length != 32) {
            throw new IllegalStateException("Vínculo de revogação inválido.");
        }
        revogacaoTokenHash = hash.clone();
    }

    public boolean correspondeAoCanal(byte[] hash) {
        return revogacaoTokenHash == null ? hash == null
                : hash != null && java.security.MessageDigest.isEqual(revogacaoTokenHash, hash);
    }

    @Column(name = "access_token_jti")
    private String accessTokenJti;

    @Enumerated(EnumType.ORDINAL)
    @Column(nullable = false)
    private StatusEnum status;

    @Column(name = "expira_em", nullable = false)
    private LocalDateTime expiraEm;

    @Column(name = "revogado_em")
    private LocalDateTime revogadoEm;

    @Column(name = "revogado_por")
    private Long revogadoPor;

    @Column(name = "motivo_revogacao")
    private String motivoRevogacao;

    private String ip;

    @Column(name = "user_agent")
    private String userAgent;

    public UsuarioSessaoModel(
            UsuarioModel usuario,
            String refreshTokenHash,
            String accessTokenJti,
            LocalDateTime expiraEm,
            String ip,
            String userAgent
    ) {
        this.usuario = usuario;
        this.refreshTokenHash = refreshTokenHash;
        this.accessTokenJti = accessTokenJti;
        this.expiraEm = expiraEm;
        this.ip = ip;
        this.userAgent = userAgent;
        this.status = StatusEnum.ATIVO;
    }

    /**
     * Cria uma sessão para um vínculo ativo carregado na unidade da sessão.
     * A chave estrangeira composta também verifica o usuário no banco.
     */
    public static UsuarioSessaoModel criarComIdentidadeExterna(
            UsuarioModel usuario,
            UsuarioIdentidadeExternaModel vinculo,
            String refreshTokenHash,
            String accessTokenJti,
            LocalDateTime expiraEm,
            String ip,
            String userAgent
    ) {
        if (usuario == null || usuario.getId() == null || usuario.getId() <= 0L
                || vinculo == null || vinculo.getId() == null || vinculo.getId() <= 0L
                || !vinculo.estaAtivo() || !usuario.getId().equals(vinculo.getIdUsuario())) {
            throw new ValidacaoException("Vinculo externo incompativel com a sessao.");
        }

        var sessao = new UsuarioSessaoModel(usuario, refreshTokenHash, accessTokenJti, expiraEm, ip, userAgent);
        sessao.idVinculoExterno = vinculo.getId();
        return sessao;
    }

    public void revogar(Long idUsuario, String motivoRevogacao) {
        this.status = StatusEnum.INATIVO;
        this.revogadoEm = LocalDateTime.now();
        this.revogadoPor = idUsuario;
        this.motivoRevogacao = motivoRevogacao;
    }

    public boolean estaAtiva() {
        return StatusEnum.ATIVO.equals(status)
                && revogadoEm == null
                && expiraEm.isAfter(LocalDateTime.now());
    }

    public void atualizarRefreshToken(String refreshTokenHash, String accessTokenJti, LocalDateTime expiraEm) {
        this.refreshTokenHash = refreshTokenHash;
        this.accessTokenJti = accessTokenJti;
        this.expiraEm = expiraEm;
        this.revogadoEm = null;
        this.revogadoPor = null;
        this.motivoRevogacao = null;
        this.status = StatusEnum.ATIVO;
    }
}