package com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.empresa.erp.core.exception.ValidacaoException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Vínculo explícito entre uma identidade externa e um usuário da unidade local.
 */
@Entity
@Table(name = "usuario_identidade_externa")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UsuarioIdentidadeExternaModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "id_usuario", nullable = false, updatable = false)
    private Long idUsuario;

    @JdbcTypeCode(SqlTypes.VARBINARY)
    @Column(nullable = false, length = 512, updatable = false)
    private byte[] issuer;

    @JdbcTypeCode(SqlTypes.VARBINARY)
    @Column(nullable = false, length = 255, updatable = false)
    private byte[] subject;

    @Column(name = "criado_em", nullable = false, updatable = false, secondPrecision = 6)
    private LocalDateTime criadoEm;

    @Column(name = "criado_por", nullable = false, updatable = false)
    private Long criadoPor;

    @Column(name = "revogado_em", secondPrecision = 6)
    private LocalDateTime revogadoEm;

    @Column(name = "revogado_por")
    private Long revogadoPor;

    @Column(name = "motivo_revogacao", length = 100)
    private String motivoRevogacao;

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

    public UsuarioIdentidadeExternaModel(
            Long idUsuario, String issuer, String subject, Long criadoPor, Instant criadoEm
    ) {
        this.idUsuario = validarId(idUsuario);
        this.issuer = codificarIssuer(issuer);
        this.subject = codificarSubject(subject);
        this.criadoPor = validarId(criadoPor);
        this.criadoEm = emUtc(criadoEm);
    }

    public byte[] getIssuer() {
        return issuer.clone();
    }

    public byte[] getSubject() {
        return subject.clone();
    }

    public boolean estaAtivo() {
        return revogadoEm == null;
    }

    public void revogar(Long ator, String motivo, Instant instante) {
        if (!estaAtivo()) {
            throw new ValidacaoException("Vinculo externo ja revogado.");
        }

        Long atorValidado = validarId(ator);
        LocalDateTime data = emUtc(instante);
        if (data.isBefore(criadoEm) || motivo == null || motivo.isBlank()
                || motivo.codePointCount(0, motivo.length()) > 100) {
            throw new ValidacaoException("Dados de revogacao invalidos.");
        }

        revogadoEm = data;
        revogadoPor = atorValidado;
        motivoRevogacao = motivo;
    }

    private static Long validarId(Long id) {
        if (id == null || id <= 0L) {
            throw new ValidacaoException("Identificador local invalido.");
        }
        return id;
    }

    private static LocalDateTime emUtc(Instant instante) {
        if (instante == null) {
            throw new ValidacaoException("Data de auditoria obrigatoria.");
        }
        var data = LocalDateTime.ofInstant(instante, ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        if (data.getYear() < 1000 || data.getYear() > 9999) {
            throw new ValidacaoException("Data de auditoria invalida.");
        }
        return data;
    }

    /**
     * Codifica o emissor em UTF-8 estrito, sem alterar o identificador.
     */
    public static byte[] codificarIssuer(String issuer) {
        return codificar(issuer, 512, false);
    }

    /**
     * Codifica o identificador do titular em ASCII estrito, sem alterá-lo.
     */
    public static byte[] codificarSubject(String subject) {
        return codificar(subject, 255, true);
    }

    private static byte[] codificar(String valor, int limite, boolean ascii) {
        if (valor == null || valor.isBlank() || valor.length() > limite) {
            throw new ValidacaoException("Identificador externo invalido.");
        }

        try {
            var charset = ascii ? StandardCharsets.US_ASCII : StandardCharsets.UTF_8;
            ByteBuffer buffer = charset.newEncoder().encode(CharBuffer.wrap(valor));
            if (buffer.remaining() > limite) {
                throw new ValidacaoException("Identificador externo invalido.");
            }
            byte[] bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            return bytes;
        } catch (CharacterCodingException exception) {
            throw new ValidacaoException("Identificador externo invalido.");
        }
    }
}
