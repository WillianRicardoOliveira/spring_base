package com.empresa.erp.domain.configuracao.estabelecimento.model;

import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.record.AtualizaEstabelecimentoRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.record.EstabelecimentoRecord;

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
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Table(name = "estabelecimento")
@Entity(name = "EstabelecimentoModel")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(of = "id", callSuper = false)
public class EstabelecimentoModel extends AuditoriaModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_empresa", nullable = false)
    private EmpresaModel empresa;

    @Column(nullable = false, length = 100)
    private String nome;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private TipoEstabelecimentoEnum tipo;

    @Column(nullable = false, length = 2)
    private String pais;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_documento_fiscal", length = 30)
    private TipoDocumentoFiscalEnum tipoDocumentoFiscal;

    @Column(name = "documento_fiscal", length = 30)
    private String documentoFiscal;

    @Column(name = "inscricao_estadual", length = 30)
    private String inscricaoEstadual;

    @Column(name = "inscricao_municipal", length = 30)
    private String inscricaoMunicipal;

    @Enumerated(EnumType.ORDINAL)
    @Column(nullable = false)
    private StatusEnum status;

    public EstabelecimentoModel(
            EmpresaModel empresa,
            EstabelecimentoRecord dados
    ) {
        this.empresa = empresa;
        this.nome = normalizarTexto(dados.nome());
        this.tipo = dados.tipo();
        this.pais = normalizarPais(dados.pais());
        this.tipoDocumentoFiscal = dados.tipoDocumentoFiscal();
        this.documentoFiscal =
                normalizarDocumentoFiscalOpcional(dados.documentoFiscal());
        this.inscricaoEstadual =
                normalizarTextoOpcional(dados.inscricaoEstadual());
        this.inscricaoMunicipal =
                normalizarTextoOpcional(dados.inscricaoMunicipal());
        this.status = StatusEnum.ATIVO;
    }

    public void atualizar(AtualizaEstabelecimentoRecord dados) {
        this.nome = normalizarTexto(dados.nome());
        this.tipo = dados.tipo();
        this.pais = normalizarPais(dados.pais());
        this.tipoDocumentoFiscal = dados.tipoDocumentoFiscal();
        this.documentoFiscal =
                normalizarDocumentoFiscalOpcional(dados.documentoFiscal());
        this.inscricaoEstadual =
                normalizarTextoOpcional(dados.inscricaoEstadual());
        this.inscricaoMunicipal =
                normalizarTextoOpcional(dados.inscricaoMunicipal());
    }

    public void inativar() {
        this.status = StatusEnum.INATIVO;
    }

    public void remover(Long idUsuario) {
        this.status = StatusEnum.REMOVIDO;
        registrarRemocao(idUsuario);
    }

    private String normalizarTexto(String texto) {
        return texto == null
                ? null
                : texto.trim().replaceAll("\\s+", " ");
    }

    private String normalizarTextoOpcional(String texto) {
        String textoNormalizado = normalizarTexto(texto);

        return textoNormalizado == null || textoNormalizado.isBlank()
                ? null
                : textoNormalizado;
    }

    private String normalizarPais(String pais) {
        String paisNormalizado = normalizarTexto(pais);

        return paisNormalizado == null
                ? null
                : paisNormalizado.toUpperCase();
    }

    private String normalizarDocumentoFiscalOpcional(
            String documentoFiscal
    ) {
        String documentoFiscalNormalizado =
                documentoFiscal == null
                        ? null
                        : documentoFiscal.replaceAll("\\D", "");

        return documentoFiscalNormalizado == null ||
                documentoFiscalNormalizado.isBlank()
                ? null
                : documentoFiscalNormalizado;
    }
}