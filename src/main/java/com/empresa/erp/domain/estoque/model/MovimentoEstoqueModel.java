package com.empresa.erp.domain.estoque.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

import com.empresa.erp.core.exception.ValidacaoException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity(name = "MovimentoEstoqueModel")
@Table(name = "movimento_estoque")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MovimentoEstoqueModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "id_organizacao", nullable = false, updatable = false)
    private Long idOrganizacao;

    @Column(name = "id_estabelecimento", nullable = false, updatable = false)
    private Long idEstabelecimento;

    @Column(name = "id_produto", nullable = false, updatable = false)
    private Long idProduto;

    @Column(name = "id_unidade_medida", nullable = false, updatable = false)
    private Long idUnidadeMedida;

    @Column(name = "id_usuario", nullable = false, updatable = false)
    private Long idUsuario;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 7, updatable = false)
    private Tipo tipo;

    @Column(nullable = false, precision = 19, scale = 6, updatable = false)
    private BigDecimal quantidade;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "chave_idempotencia", nullable = false, length = 16, updatable = false)
    private UUID chaveIdempotencia;

    @Column(name = "referencia_origem", length = 160, updatable = false)
    private String referenciaOrigem;

    @Column(name = "motivo_estorno", length = 250, updatable = false)
    private String motivoEstorno;

    @Column(name = "id_movimento_original", updatable = false)
    private Long idMovimentoOriginal;

    @Generated(event = EventType.INSERT)
    @Column(name = "registrado_em", nullable = false, insertable = false, updatable = false)
    private LocalDateTime registradoEm;

    public static MovimentoEstoqueModel entrada(long idOrganizacao, long idEstabelecimento,
            long idProduto, long idUnidadeMedida, long idUsuario, BigDecimal quantidade,
            UUID chaveIdempotencia, String referenciaOrigem) {
        return movimentoComReferencia(Tipo.ENTRADA, idOrganizacao, idEstabelecimento, idProduto,
                idUnidadeMedida, idUsuario, quantidade, chaveIdempotencia, referenciaOrigem);
    }

    public static MovimentoEstoqueModel saida(long idOrganizacao, long idEstabelecimento,
            long idProduto, long idUnidadeMedida, long idUsuario, BigDecimal quantidade,
            UUID chaveIdempotencia, String referenciaOrigem) {
        return movimentoComReferencia(Tipo.SAIDA, idOrganizacao, idEstabelecimento, idProduto,
                idUnidadeMedida, idUsuario, quantidade, chaveIdempotencia, referenciaOrigem);
    }

    private static MovimentoEstoqueModel movimentoComReferencia(Tipo tipo, long idOrganizacao,
            long idEstabelecimento, long idProduto, long idUnidadeMedida, long idUsuario, BigDecimal quantidade,
            UUID chaveIdempotencia, String referenciaOrigem) {
        String operacao = tipo == Tipo.ENTRADA ? "entrada" : "saida";
        if (idOrganizacao <= 0 || idEstabelecimento <= 0 || idProduto <= 0 || idUnidadeMedida <= 0 || idUsuario <= 0) {
            throw new ValidacaoException("Identificadores da " + operacao + " de estoque invalidos.");
        }
        if (quantidade == null || quantidade.signum() <= 0 || quantidade.scale() > 6
                || (long) quantidade.precision() - quantidade.scale() > 13) {
            throw new ValidacaoException("Quantidade da " + operacao + " invalida.");
        }
        if (chaveIdempotencia == null) {
            throw new ValidacaoException("Chave de idempotencia obrigatoria.");
        }
        if (referenciaOrigem == null || referenciaOrigem.isBlank() || referenciaOrigem.strip().length() > 160) {
            throw new ValidacaoException("Referencia documental da " + operacao + " invalida.");
        }

        MovimentoEstoqueModel movimento = new MovimentoEstoqueModel();
        movimento.idOrganizacao = idOrganizacao;
        movimento.idEstabelecimento = idEstabelecimento;
        movimento.idProduto = idProduto;
        movimento.idUnidadeMedida = idUnidadeMedida;
        movimento.idUsuario = idUsuario;
        movimento.tipo = tipo;
        movimento.quantidade = quantidade;
        movimento.chaveIdempotencia = chaveIdempotencia;
        movimento.referenciaOrigem = referenciaOrigem.strip();
        return movimento;
    }

    public MovimentoEstoqueModel estornar(long idUsuario, UUID chaveIdempotencia, String motivo) {
        if (id == null || id <= 0 || tipo != Tipo.ENTRADA) {
            throw new ValidacaoException("O estorno exige uma entrada de estoque registrada.");
        }
        if (idUsuario <= 0) {
            throw new ValidacaoException("Usuario do estorno invalido.");
        }
        if (chaveIdempotencia == null) {
            throw new ValidacaoException("Chave de idempotencia obrigatoria.");
        }
        if (motivo == null || motivo.isBlank() || motivo.strip().length() > 250) {
            throw new ValidacaoException("Motivo do estorno invalido.");
        }

        MovimentoEstoqueModel estorno = new MovimentoEstoqueModel();
        estorno.idOrganizacao = idOrganizacao;
        estorno.idEstabelecimento = idEstabelecimento;
        estorno.idProduto = idProduto;
        estorno.idUnidadeMedida = idUnidadeMedida;
        estorno.idUsuario = idUsuario;
        estorno.tipo = Tipo.ESTORNO;
        estorno.quantidade = quantidade;
        estorno.chaveIdempotencia = chaveIdempotencia;
        estorno.motivoEstorno = motivo.strip();
        estorno.idMovimentoOriginal = id;
        return estorno;
    }

    public enum Tipo {
        ENTRADA, ESTORNO, SAIDA
    }
}
