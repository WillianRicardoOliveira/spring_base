package com.empresa.erp.domain.configuracao.empresa.model;

import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.record.AtualizaEmpresaRecord;
import com.empresa.erp.domain.configuracao.empresa.record.EmpresaRecord;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinColumns;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Table(name = "empresa")
@Entity(name = "EmpresaModel")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(of = "id", callSuper = false)
public class EmpresaModel extends AuditoriaModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "id_organizacao",
            nullable = false
    )
    private OrganizacaoModel organizacao;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumns({
            @JoinColumn(
                    name = "id_organizacao",
                    referencedColumnName = "id_organizacao",
                    insertable = false,
                    updatable = false
            ),
            @JoinColumn(
                    name = "id_empresa_controladora",
                    referencedColumnName = "id",
                    insertable = false,
                    updatable = false
            )
    })
    private EmpresaModel empresaControladora;

    @Column(name = "id_empresa_controladora")
    private Long idEmpresaControladora;

    @Column(nullable = false, length = 100)
    private String nome;

    @Column(name = "razao_social", nullable = false, length = 150)
    private String razaoSocial;

    @Column(nullable = false, length = 2)
    private String pais;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_documento_fiscal", nullable = false, length = 30)
    private TipoDocumentoFiscalEnum tipoDocumentoFiscal;

    @Column(name = "documento_fiscal", nullable = false, length = 30)
    private String documentoFiscal;

    @Column(name = "inscricao_estadual", length = 30)
    private String inscricaoEstadual;

    @Column(name = "inscricao_municipal", length = 30)
    private String inscricaoMunicipal;

    @Enumerated(EnumType.ORDINAL)
    @Column(nullable = false)
    private StatusEnum status;

    public EmpresaModel(
            OrganizacaoModel organizacao,
            EmpresaModel empresaControladora,
            EmpresaRecord dados
    ) {
        this.organizacao = organizacao;
        this.empresaControladora = empresaControladora;
        this.idEmpresaControladora = empresaControladora == null
                ? null
                : empresaControladora.getId();
        this.nome = normalizarTexto(dados.nome());
        this.razaoSocial = normalizarTexto(dados.razaoSocial());
        this.pais = normalizarPais(dados.pais());
        this.tipoDocumentoFiscal = dados.tipoDocumentoFiscal();
        this.documentoFiscal =
                normalizarDocumentoFiscal(dados.documentoFiscal());
        this.inscricaoEstadual =
                normalizarTextoOpcional(dados.inscricaoEstadual());
        this.inscricaoMunicipal =
                normalizarTextoOpcional(dados.inscricaoMunicipal());
        this.status = StatusEnum.ATIVO;
    }

    public void atualizar(
            EmpresaModel empresaControladora,
            AtualizaEmpresaRecord dados
    ) {
        this.empresaControladora = empresaControladora;
        this.idEmpresaControladora = empresaControladora == null
                ? null
                : empresaControladora.getId();
        this.nome = normalizarTexto(dados.nome());
        this.razaoSocial = normalizarTexto(dados.razaoSocial());
        this.pais = normalizarPais(dados.pais());
        this.tipoDocumentoFiscal = dados.tipoDocumentoFiscal();
        this.documentoFiscal =
                normalizarDocumentoFiscal(dados.documentoFiscal());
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

    private String normalizarDocumentoFiscal(String documentoFiscal) {
        return documentoFiscal == null
                ? null
                : documentoFiscal.replaceAll("\\D", "");
    }
}