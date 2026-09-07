package com.empresa.erp.domain.configuracao.empresa.record;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;

class EmpresaRecordsValidationTest {

    private static Validator validator;

    @BeforeAll
    static void setUp() {
        validator = Validation
                .buildDefaultValidatorFactory()
                .getValidator();
    }

    @Test
    @DisplayName("Deve aceitar cadastro de empresa valido")
    void deveAceitarCadastroDeEmpresaValido() {
        var dados = criarEmpresaRecord();

        Set<ConstraintViolation<EmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com nome nulo")
    void deveRejeitarCadastroComNomeNulo() {
        var dados = new EmpresaRecord(
                null,
                null,
                "Empresa Exemplo Ltda",
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "10409614000185",
                null,
                null
        );

        Set<ConstraintViolation<EmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com nome em branco")
    void deveRejeitarCadastroComNomeEmBranco() {
        var dados = new EmpresaRecord(
                null,
                " ",
                "Empresa Exemplo Ltda",
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "10409614000185",
                null,
                null
        );

        Set<ConstraintViolation<EmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com nome acima do limite")
    void deveRejeitarCadastroComNomeAcimaDoLimite() {
        var dados = new EmpresaRecord(
                null,
                "A".repeat(101),
                "Empresa Exemplo Ltda",
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "10409614000185",
                null,
                null
        );

        Set<ConstraintViolation<EmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com razao social nula")
    void deveRejeitarCadastroComRazaoSocialNula() {
        var dados = new EmpresaRecord(
                null,
                "Empresa Exemplo",
                null,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "10409614000185",
                null,
                null
        );

        Set<ConstraintViolation<EmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro com pais invalido")
    void deveRejeitarCadastroComPaisInvalido() {
        var dados = new EmpresaRecord(
                null,
                "Empresa Exemplo",
                "Empresa Exemplo Ltda",
                "BRA",
                TipoDocumentoFiscalEnum.CNPJ,
                "10409614000185",
                null,
                null
        );

        Set<ConstraintViolation<EmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro sem tipo de documento fiscal")
    void deveRejeitarCadastroSemTipoDocumentoFiscal() {
        var dados = new EmpresaRecord(
                null,
                "Empresa Exemplo",
                "Empresa Exemplo Ltda",
                "BR",
                null,
                "10409614000185",
                null,
                null
        );

        Set<ConstraintViolation<EmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar cadastro sem documento fiscal")
    void deveRejeitarCadastroSemDocumentoFiscal() {
        var dados = new EmpresaRecord(
                null,
                "Empresa Exemplo",
                "Empresa Exemplo Ltda",
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                null,
                null,
                null
        );

        Set<ConstraintViolation<EmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isNotEmpty();
    }

    @Test
    @DisplayName("Deve aceitar atualizacao valida")
    void deveAceitarAtualizacaoValida() {
        var dados = criarAtualizaEmpresaRecord();

        Set<ConstraintViolation<AtualizaEmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar atualizacao sem id")
    void deveRejeitarAtualizacaoSemId() {
        var dados = new AtualizaEmpresaRecord(
                null,
                null,
                "Empresa Atualizada",
                "Empresa Atualizada Ltda",
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "10409614000185",
                null,
                null
        );

        Set<ConstraintViolation<AtualizaEmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar atualizacao com nome em branco")
    void deveRejeitarAtualizacaoComNomeEmBranco() {
        var dados = new AtualizaEmpresaRecord(
                1L,
                null,
                "",
                "Empresa Atualizada Ltda",
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "10409614000185",
                null,
                null
        );

        Set<ConstraintViolation<AtualizaEmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isNotEmpty();
    }

    @Test
    @DisplayName("Deve rejeitar atualizacao com nome acima do limite")
    void deveRejeitarAtualizacaoComNomeAcimaDoLimite() {
        var dados = new AtualizaEmpresaRecord(
                1L,
                null,
                "A".repeat(101),
                "Empresa Atualizada Ltda",
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "10409614000185",
                null,
                null
        );

        Set<ConstraintViolation<AtualizaEmpresaRecord>> violacoes =
                validator.validate(dados);

        assertThat(violacoes).isNotEmpty();
    }

    private EmpresaRecord criarEmpresaRecord() {
        return new EmpresaRecord(
                null,
                "Empresa Exemplo",
                "Empresa Exemplo Ltda",
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "10409614000185",
                null,
                null
        );
    }

    private AtualizaEmpresaRecord criarAtualizaEmpresaRecord() {
        return new AtualizaEmpresaRecord(
                1L,
                null,
                "Empresa Atualizada",
                "Empresa Atualizada Ltda",
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "10409614000185",
                null,
                null
        );
    }
}