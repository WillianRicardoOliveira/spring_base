package com.empresa.erp.domain.configuracao.empresa.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.record.AtualizaEmpresaRecord;
import com.empresa.erp.domain.configuracao.empresa.record.EmpresaRecord;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

class EmpresaModelTest {

    @Test
    @DisplayName(
            "Deve criar empresa ativa vinculada a organizacao e normalizar dados"
    )
    void deveCriarEmpresaAtivaVinculadaAOrganizacaoENormalizarDados() {
        var organizacao =
                new OrganizacaoModel("Organizacao Exemplo");

        var dados =
                criarEmpresaRecord(
                        "  Empresa   Exemplo  ",
                        "  Empresa   Exemplo   Ltda  ",
                        " br ",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "10.409.614/0001-85",
                        "  9046329101  ",
                        "  123456  "
                );

        var empresa = new EmpresaModel(
                organizacao,
                null,
                dados
        );

        assertThat(empresa.getOrganizacao())
                .isSameAs(organizacao);

        assertThat(empresa.getEmpresaControladora())
                .isNull();

        assertThat(empresa.getIdEmpresaControladora())
                .isNull();

        assertThat(empresa.getNome())
                .isEqualTo("Empresa Exemplo");

        assertThat(empresa.getRazaoSocial())
                .isEqualTo("Empresa Exemplo Ltda");

        assertThat(empresa.getPais())
                .isEqualTo("BR");

        assertThat(empresa.getTipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.CNPJ);

        assertThat(empresa.getDocumentoFiscal())
                .isEqualTo("10409614000185");

        assertThat(empresa.getInscricaoEstadual())
                .isEqualTo("9046329101");

        assertThat(empresa.getInscricaoMunicipal())
                .isEqualTo("123456");

        assertThat(empresa.getStatus())
                .isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    @DisplayName(
            "Deve criar empresa vinculada a empresa controladora"
    )
    void deveCriarEmpresaVinculadaAEmpresaControladora() {
        var organizacao =
                new OrganizacaoModel("Organizacao Exemplo");

        var empresaControladora =
                criarEmpresaComId(
                        10L,
                        organizacao,
                        "Empresa Controladora"
                );

        var empresa = new EmpresaModel(
                organizacao,
                empresaControladora,
                criarEmpresaRecord("Empresa Controlada")
        );

        assertThat(empresa.getEmpresaControladora())
                .isSameAs(empresaControladora);

        assertThat(empresa.getIdEmpresaControladora())
                .isEqualTo(10L);
    }

    @Test
    @DisplayName(
            "Deve atualizar e normalizar dados sem alterar organizacao"
    )
    void deveAtualizarENormalizarDadosSemAlterarOrganizacao() {
        var organizacao =
                new OrganizacaoModel("Organizacao Exemplo");

        var empresa = new EmpresaModel(
                organizacao,
                null,
                criarEmpresaRecord("Empresa Exemplo")
        );

        var empresaControladora =
                criarEmpresaComId(
                        20L,
                        organizacao,
                        "Empresa Controladora"
                );

        empresa.atualizar(
                empresaControladora,
                criarAtualizaEmpresaRecord(
                        1L,
                        "  Empresa   Atualizada  ",
                        "  Empresa   Atualizada   Ltda  ",
                        " py ",
                        TipoDocumentoFiscalEnum.RUC,
                        "80020753-0",
                        "  ",
                        null
                )
        );

        assertThat(empresa.getNome())
                .isEqualTo("Empresa Atualizada");

        assertThat(empresa.getRazaoSocial())
                .isEqualTo("Empresa Atualizada Ltda");

        assertThat(empresa.getPais())
                .isEqualTo("PY");

        assertThat(empresa.getTipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.RUC);

        assertThat(empresa.getDocumentoFiscal())
                .isEqualTo("800207530");

        assertThat(empresa.getInscricaoEstadual())
                .isNull();

        assertThat(empresa.getInscricaoMunicipal())
                .isNull();

        assertThat(empresa.getEmpresaControladora())
                .isSameAs(empresaControladora);

        assertThat(empresa.getIdEmpresaControladora())
                .isEqualTo(20L);

        assertThat(empresa.getOrganizacao())
                .isSameAs(organizacao);
    }

    @Test
    @DisplayName(
            "Deve inativar empresa sem alterar organizacao"
    )
    void deveInativarEmpresaSemAlterarOrganizacao() {
        var organizacao =
                new OrganizacaoModel("Organizacao Exemplo");

        var empresa = new EmpresaModel(
                organizacao,
                null,
                criarEmpresaRecord("Empresa Exemplo")
        );

        empresa.inativar();

        assertThat(empresa.getStatus())
                .isEqualTo(StatusEnum.INATIVO);

        assertThat(empresa.getOrganizacao())
                .isSameAs(organizacao);
    }

    @Test
    @DisplayName(
            "Deve remover empresa registrando auditoria sem alterar organizacao"
    )
    void deveRemoverEmpresaRegistrandoAuditoriaSemAlterarOrganizacao() {
        var organizacao =
                new OrganizacaoModel("Organizacao Exemplo");

        var empresa = new EmpresaModel(
                organizacao,
                null,
                criarEmpresaRecord("Empresa Exemplo")
        );

        empresa.remover(10L);

        assertThat(empresa.getStatus())
                .isEqualTo(StatusEnum.REMOVIDO);

        assertThat(empresa.getRemovidoPor())
                .isEqualTo(10L);

        assertThat(empresa.getRemovidoEm())
                .isNotNull();

        assertThat(empresa.getOrganizacao())
                .isSameAs(organizacao);
    }

    private EmpresaModel criarEmpresaComId(
            Long id,
            OrganizacaoModel organizacao,
            String nome
    ) {
        var empresa = new EmpresaModel(
                organizacao,
                null,
                criarEmpresaRecord(nome)
        );

        ReflectionTestUtils.setField(
                empresa,
                "id",
                id
        );

        return empresa;
    }

    private EmpresaRecord criarEmpresaRecord(String nome) {
        return criarEmpresaRecord(
                nome,
                nome + " Ltda",
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "10.409.614/0001-85",
                null,
                null
        );
    }

    private EmpresaRecord criarEmpresaRecord(
            String nome,
            String razaoSocial,
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal,
            String inscricaoEstadual,
            String inscricaoMunicipal
    ) {
        return new EmpresaRecord(
                null,
                nome,
                razaoSocial,
                pais,
                tipoDocumentoFiscal,
                documentoFiscal,
                inscricaoEstadual,
                inscricaoMunicipal
        );
    }

    private AtualizaEmpresaRecord criarAtualizaEmpresaRecord(
            Long id,
            String nome,
            String razaoSocial,
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal,
            String inscricaoEstadual,
            String inscricaoMunicipal
    ) {
        return new AtualizaEmpresaRecord(
                id,
                null,
                nome,
                razaoSocial,
                pais,
                tipoDocumentoFiscal,
                documentoFiscal,
                inscricaoEstadual,
                inscricaoMunicipal
        );
    }
}