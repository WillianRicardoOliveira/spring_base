package com.empresa.erp.domain.configuracao.estabelecimento.record;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.empresa.record.EmpresaRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.estabelecimento.model.TipoEstabelecimentoEnum;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

class EstabelecimentoResponseRecordsTest {

    @Test
    @DisplayName("Deve criar detalhe a partir do model")
    void deveCriarDetalheAPartirDoModel() {
        var estabelecimento = criarEstabelecimento();

        var detalhe =
                new DetalheEstabelecimentoRecord(
                        estabelecimento
                );

        assertThat(detalhe.id())
                .isEqualTo(2L);

        assertThat(detalhe.idEmpresa())
                .isEqualTo(1L);

        assertThat(detalhe.empresa())
                .isEqualTo("Empresa Exemplo");

        assertThat(detalhe.nome())
                .isEqualTo("Filial Curitiba");

        assertThat(detalhe.tipo())
                .isEqualTo(TipoEstabelecimentoEnum.FILIAL);

        assertThat(detalhe.pais())
                .isEqualTo("BR");

        assertThat(detalhe.tipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.CNPJ);

        assertThat(detalhe.documentoFiscal())
                .isEqualTo("12345678000199");

        assertThat(detalhe.inscricaoEstadual())
                .isEqualTo("9046329101");

        assertThat(detalhe.inscricaoMunicipal())
                .isEqualTo("123456");

        assertThat(detalhe.status())
                .isEqualTo(StatusEnum.ATIVO);

        assertThat(detalhe.auditoria())
                .isNotNull();
    }

    @Test
    @DisplayName("Deve criar detalhe sem documento fiscal")
    void deveCriarDetalheSemDocumentoFiscal() {
        var estabelecimento =
                criarEstabelecimentoSemDocumentoFiscal();

        var detalhe =
                new DetalheEstabelecimentoRecord(
                        estabelecimento
                );

        assertThat(detalhe.tipoDocumentoFiscal())
                .isNull();

        assertThat(detalhe.documentoFiscal())
                .isNull();

        assertThat(detalhe.inscricaoEstadual())
                .isNull();

        assertThat(detalhe.inscricaoMunicipal())
                .isNull();
    }

    @Test
    @DisplayName("Deve criar item de listagem a partir do model")
    void deveCriarItemDeListagemAPartirDoModel() {
        var estabelecimento = criarEstabelecimento();

        var lista =
                new ListaEstabelecimentoRecord(
                        estabelecimento
                );

        assertThat(lista.id())
                .isEqualTo(2L);

        assertThat(lista.idEmpresa())
                .isEqualTo(1L);

        assertThat(lista.empresa())
                .isEqualTo("Empresa Exemplo");

        assertThat(lista.nome())
                .isEqualTo("Filial Curitiba");

        assertThat(lista.tipo())
                .isEqualTo(TipoEstabelecimentoEnum.FILIAL);

        assertThat(lista.pais())
                .isEqualTo("BR");

        assertThat(lista.tipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.CNPJ);

        assertThat(lista.documentoFiscal())
                .isEqualTo("12345678000199");

        assertThat(lista.status())
                .isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Deve refletir status inativo")
    void deveRefletirStatusInativo() {
        var estabelecimento = criarEstabelecimento();

        estabelecimento.inativar();

        var detalhe =
                new DetalheEstabelecimentoRecord(
                        estabelecimento
                );

        assertThat(detalhe.status())
                .isEqualTo(StatusEnum.INATIVO);
    }

    private EstabelecimentoModel criarEstabelecimento() {
        var estabelecimento = new EstabelecimentoModel(
                criarEmpresa(),
                new EstabelecimentoRecord(
                        1L,
                        "Filial Curitiba",
                        TipoEstabelecimentoEnum.FILIAL,
                        "BR",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12.345.678/0001-99",
                        "9046329101",
                        "123456"
                )
        );

        ReflectionTestUtils.setField(
                estabelecimento,
                "id",
                2L
        );

        return estabelecimento;
    }

    private EstabelecimentoModel criarEstabelecimentoSemDocumentoFiscal() {
        var estabelecimento = new EstabelecimentoModel(
                criarEmpresa(),
                new EstabelecimentoRecord(
                        1L,
                        "Deposito Central",
                        TipoEstabelecimentoEnum.UNIDADE,
                        "BR",
                        null,
                        null,
                        null,
                        null
                )
        );

        ReflectionTestUtils.setField(
                estabelecimento,
                "id",
                3L
        );

        return estabelecimento;
    }

    private EmpresaModel criarEmpresa() {
        var organizacao =
                new OrganizacaoModel(
                        "Organizacao Principal"
                );

        ReflectionTestUtils.setField(
                organizacao,
                "id",
                1L
        );

        var empresa = new EmpresaModel(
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

        ReflectionTestUtils.setField(
                empresa,
                "id",
                1L
        );

        return empresa;
    }
}