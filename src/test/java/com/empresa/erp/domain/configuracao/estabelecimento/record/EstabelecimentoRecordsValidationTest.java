package com.empresa.erp.domain.configuracao.estabelecimento.record;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.model.TipoEstabelecimentoEnum;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

class EstabelecimentoRecordsValidationTest {

    private static Validator validator;

    @BeforeAll
    static void setUp() {
        validator = Validation
                .buildDefaultValidatorFactory()
                .getValidator();
    }

    @Test
    @DisplayName("Deve aceitar cadastro valido")
    void deveAceitarCadastroValido() {
        var dados = criarEstabelecimentoRecordValido();

        assertThat(validator.validate(dados))
                .isEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro sem empresa")
    void deveRejeitarCadastroSemEmpresa() {
        var dados = new EstabelecimentoRecord(
                null,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com nome nulo")
    void deveRejeitarCadastroComNomeNulo() {
        var dados = new EstabelecimentoRecord(
                1L,
                null,
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com nome em branco")
    void deveRejeitarCadastroComNomeEmBranco() {
        var dados = new EstabelecimentoRecord(
                1L,
                " ",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com nome acima do limite")
    void deveRejeitarCadastroComNomeAcimaDoLimite() {
        var dados = new EstabelecimentoRecord(
                1L,
                "A".repeat(101),
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro sem tipo")
    void deveRejeitarCadastroSemTipo() {
        var dados = new EstabelecimentoRecord(
                1L,
                "Filial Curitiba",
                null,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro sem pais")
    void deveRejeitarCadastroSemPais() {
        var dados = new EstabelecimentoRecord(
                1L,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                null,
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com pais em branco")
    void deveRejeitarCadastroComPaisEmBranco() {
        var dados = new EstabelecimentoRecord(
                1L,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                " ",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com pais fora do tamanho")
    void deveRejeitarCadastroComPaisForaDoTamanho() {
        var dados = new EstabelecimentoRecord(
                1L,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                "BRA",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com documento fiscal acima do limite")
    void deveRejeitarCadastroComDocumentoFiscalAcimaDoLimite() {
        var dados = new EstabelecimentoRecord(
                1L,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "1".repeat(31),
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com inscricao estadual acima do limite")
    void deveRejeitarCadastroComInscricaoEstadualAcimaDoLimite() {
        var dados = new EstabelecimentoRecord(
                1L,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                "1".repeat(31),
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com inscricao municipal acima do limite")
    void deveRejeitarCadastroComInscricaoMunicipalAcimaDoLimite() {
        var dados = new EstabelecimentoRecord(
                1L,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                "1".repeat(31)
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve aceitar atualizacao valida")
    void deveAceitarAtualizacaoValida() {
        var dados = criarAtualizaEstabelecimentoRecordValido();

        assertThat(validator.validate(dados))
                .isEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar atualizacao sem id")
    void deveRejeitarAtualizacaoSemId() {
        var dados = new AtualizaEstabelecimentoRecord(
                null,
                "Filial Atualizada",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar atualizacao com nome em branco")
    void deveRejeitarAtualizacaoComNomeEmBranco() {
        var dados = new AtualizaEstabelecimentoRecord(
                1L,
                "",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar atualizacao com nome acima do limite")
    void deveRejeitarAtualizacaoComNomeAcimaDoLimite() {
        var dados = new AtualizaEstabelecimentoRecord(
                1L,
                "A".repeat(101),
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar atualizacao sem tipo")
    void deveRejeitarAtualizacaoSemTipo() {
        var dados = new AtualizaEstabelecimentoRecord(
                1L,
                "Filial Atualizada",
                null,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar atualizacao sem pais")
    void deveRejeitarAtualizacaoSemPais() {
        var dados = new AtualizaEstabelecimentoRecord(
                1L,
                "Filial Atualizada",
                TipoEstabelecimentoEnum.FILIAL,
                null,
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar atualizacao com pais fora do tamanho")
    void deveRejeitarAtualizacaoComPaisForaDoTamanho() {
        var dados = new AtualizaEstabelecimentoRecord(
                1L,
                "Filial Atualizada",
                TipoEstabelecimentoEnum.FILIAL,
                "BRA",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar atualizacao com documento fiscal acima do limite")
    void deveRejeitarAtualizacaoComDocumentoFiscalAcimaDoLimite() {
        var dados = new AtualizaEstabelecimentoRecord(
                1L,
                "Filial Atualizada",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "1".repeat(31),
                null,
                null
        );

        assertThat(validator.validate(dados))
                .isNotEmpty();
    }

    private EstabelecimentoRecord criarEstabelecimentoRecordValido() {
        return new EstabelecimentoRecord(
                1L,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );
    }

    private AtualizaEstabelecimentoRecord
            criarAtualizaEstabelecimentoRecordValido() {
        return new AtualizaEstabelecimentoRecord(
                1L,
                "Filial Atualizada",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199",
                null,
                null
        );
    }
}