package com.empresa.erp.domain.configuracao.estabelecimento.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.empresa.record.EmpresaRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.record.AtualizaEstabelecimentoRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.record.EstabelecimentoRecord;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

class EstabelecimentoModelTest {

    @Test
    @DisplayName(
            "Deve criar estabelecimento ativo vinculado a empresa"
    )
    void deveCriarEstabelecimentoAtivoVinculadoAEmpresa() {
        var empresa = criarEmpresa();

        var estabelecimento = new EstabelecimentoModel(
                empresa,
                criarEstabelecimentoRecord(
                        "Filial Curitiba",
                        TipoEstabelecimentoEnum.FILIAL,
                        "BR",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12.345.678/0001-99",
                        "9046329101",
                        "123456"
                )
        );

        assertThat(estabelecimento.getEmpresa())
                .isSameAs(empresa);

        assertThat(estabelecimento.getNome())
                .isEqualTo("Filial Curitiba");

        assertThat(estabelecimento.getTipo())
                .isEqualTo(TipoEstabelecimentoEnum.FILIAL);

        assertThat(estabelecimento.getPais())
                .isEqualTo("BR");

        assertThat(estabelecimento.getTipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.CNPJ);

        assertThat(estabelecimento.getDocumentoFiscal())
                .isEqualTo("12345678000199");

        assertThat(estabelecimento.getInscricaoEstadual())
                .isEqualTo("9046329101");

        assertThat(estabelecimento.getInscricaoMunicipal())
                .isEqualTo("123456");

        assertThat(estabelecimento.getStatus())
                .isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    @DisplayName(
            "Deve normalizar dados ao criar estabelecimento"
    )
    void deveNormalizarDadosAoCriarEstabelecimento() {
        var estabelecimento = new EstabelecimentoModel(
                criarEmpresa(),
                criarEstabelecimentoRecord(
                        "  Filial   Curitiba  ",
                        TipoEstabelecimentoEnum.FILIAL,
                        " br ",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12.345.678/0001-99",
                        "  9046329101  ",
                        "  123456  "
                )
        );

        assertThat(estabelecimento.getNome())
                .isEqualTo("Filial Curitiba");

        assertThat(estabelecimento.getPais())
                .isEqualTo("BR");

        assertThat(estabelecimento.getDocumentoFiscal())
                .isEqualTo("12345678000199");

        assertThat(estabelecimento.getInscricaoEstadual())
                .isEqualTo("9046329101");

        assertThat(estabelecimento.getInscricaoMunicipal())
                .isEqualTo("123456");
    }

    @Test
    @DisplayName(
            "Deve permitir estabelecimento sem documento fiscal"
    )
    void devePermitirEstabelecimentoSemDocumentoFiscal() {
        var estabelecimento = new EstabelecimentoModel(
                criarEmpresa(),
                criarEstabelecimentoRecord(
                        "Deposito Central",
                        TipoEstabelecimentoEnum.UNIDADE,
                        "BR",
                        null,
                        " ",
                        " ",
                        null
                )
        );

        assertThat(estabelecimento.getTipoDocumentoFiscal())
                .isNull();

        assertThat(estabelecimento.getDocumentoFiscal())
                .isNull();

        assertThat(estabelecimento.getInscricaoEstadual())
                .isNull();

        assertThat(estabelecimento.getInscricaoMunicipal())
                .isNull();
    }

    @Test
    @DisplayName(
            "Deve atualizar e normalizar dados"
    )
    void deveAtualizarENormalizarDados() {
        var estabelecimento = new EstabelecimentoModel(
                criarEmpresa(),
                criarEstabelecimentoRecord(
                        "Filial Curitiba",
                        TipoEstabelecimentoEnum.FILIAL,
                        "BR",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12.345.678/0001-99",
                        "9046329101",
                        "123456"
                )
        );

        estabelecimento.atualizar(
                new AtualizaEstabelecimentoRecord(
                        1L,
                        "  Matriz   Parana  ",
                        TipoEstabelecimentoEnum.MATRIZ,
                        " py ",
                        TipoDocumentoFiscalEnum.RUC,
                        "80020753-0",
                        "  ",
                        "  789  "
                )
        );

        assertThat(estabelecimento.getNome())
                .isEqualTo("Matriz Parana");

        assertThat(estabelecimento.getTipo())
                .isEqualTo(TipoEstabelecimentoEnum.MATRIZ);

        assertThat(estabelecimento.getPais())
                .isEqualTo("PY");

        assertThat(estabelecimento.getTipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.RUC);

        assertThat(estabelecimento.getDocumentoFiscal())
                .isEqualTo("800207530");

        assertThat(estabelecimento.getInscricaoEstadual())
                .isNull();

        assertThat(estabelecimento.getInscricaoMunicipal())
                .isEqualTo("789");
    }

    @Test
    @DisplayName("Deve inativar estabelecimento")
    void deveInativarEstabelecimento() {
        var estabelecimento = criarEstabelecimento();

        estabelecimento.inativar();

        assertThat(estabelecimento.getStatus())
                .isEqualTo(StatusEnum.INATIVO);
    }

    @Test
    @DisplayName("Deve remover estabelecimento com auditoria")
    void deveRemoverEstabelecimentoComAuditoria() {
        var estabelecimento = criarEstabelecimento();

        estabelecimento.remover(10L);

        assertThat(estabelecimento.getStatus())
                .isEqualTo(StatusEnum.REMOVIDO);

        assertThat(estabelecimento.getRemovidoPor())
                .isEqualTo(10L);

        assertThat(estabelecimento.getRemovidoEm())
                .isNotNull();
    }

    private EstabelecimentoModel criarEstabelecimento() {
        return new EstabelecimentoModel(
                criarEmpresa(),
                criarEstabelecimentoRecord(
                        "Filial Curitiba",
                        TipoEstabelecimentoEnum.FILIAL,
                        "BR",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12.345.678/0001-99",
                        null,
                        null
                )
        );
    }

    private EstabelecimentoRecord criarEstabelecimentoRecord(
            String nome,
            TipoEstabelecimentoEnum tipo,
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal,
            String inscricaoEstadual,
            String inscricaoMunicipal
    ) {
        return new EstabelecimentoRecord(
                1L,
                nome,
                tipo,
                pais,
                tipoDocumentoFiscal,
                documentoFiscal,
                inscricaoEstadual,
                inscricaoMunicipal
        );
    }

    private EmpresaModel criarEmpresa() {
        var organizacao =
                new OrganizacaoModel(
                        "Organizacao Principal"
                );

        return new EmpresaModel(
                organizacao,
                null,
                new EmpresaRecord(
                        null,
                        "Empresa Exemplo",
                        "Empresa Exemplo Ltda",
                        "BR",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "10.409.614/0001-85",
                        null,
                        null
                )
        );
    }
}