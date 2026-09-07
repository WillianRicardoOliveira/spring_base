package com.empresa.erp.domain.configuracao.empresa.record;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

class EmpresaResponseRecordsTest {

    @Test
    @DisplayName("Deve criar detalhe da empresa a partir do model")
    void deveCriarDetalheDaEmpresaAPartirDoModel() {
        var empresa = criarEmpresa(
                1L,
                "Empresa Exemplo"
        );

        var detalhe =
                new DetalheEmpresaRecord(empresa);

        assertThat(detalhe.id())
                .isEqualTo(1L);

        assertThat(detalhe.idEmpresaControladora())
                .isNull();

        assertThat(detalhe.empresaControladora())
                .isNull();

        assertThat(detalhe.nome())
                .isEqualTo("Empresa Exemplo");

        assertThat(detalhe.razaoSocial())
                .isEqualTo("Empresa Exemplo Ltda");

        assertThat(detalhe.pais())
                .isEqualTo("BR");

        assertThat(detalhe.tipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.CNPJ);

        assertThat(detalhe.documentoFiscal())
                .isEqualTo("10409614000185");

        assertThat(detalhe.status())
                .isEqualTo(StatusEnum.ATIVO);

        assertThat(detalhe.auditoria())
                .isNotNull();
    }

    @Test
    @DisplayName("Deve criar detalhe da empresa com empresa controladora")
    void deveCriarDetalheDaEmpresaComEmpresaControladora() {
        var organizacao =
                criarOrganizacao();

        var empresaControladora =
                criarEmpresa(
                        10L,
                        organizacao,
                        null,
                        "Empresa Controladora"
                );

        var empresa =
                criarEmpresa(
                        2L,
                        organizacao,
                        empresaControladora,
                        "Empresa Controlada"
                );

        var detalhe =
                new DetalheEmpresaRecord(empresa);

        assertThat(detalhe.idEmpresaControladora())
                .isEqualTo(10L);

        assertThat(detalhe.empresaControladora())
                .isEqualTo("Empresa Controladora");
    }

    @Test
    @DisplayName("Deve criar item de listagem a partir do model")
    void deveCriarItemDeListagemAPartirDoModel() {
        var empresa = criarEmpresa(
                2L,
                "Segunda Empresa"
        );

        var lista =
                new ListaEmpresaRecord(empresa);

        assertThat(lista.id())
                .isEqualTo(2L);

        assertThat(lista.idEmpresaControladora())
                .isNull();

        assertThat(lista.empresaControladora())
                .isNull();

        assertThat(lista.nome())
                .isEqualTo("Segunda Empresa");

        assertThat(lista.razaoSocial())
                .isEqualTo("Segunda Empresa Ltda");

        assertThat(lista.pais())
                .isEqualTo("BR");

        assertThat(lista.tipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.CNPJ);

        assertThat(lista.documentoFiscal())
                .isEqualTo("10409614000185");

        assertThat(lista.status())
                .isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Deve criar item de listagem com empresa controladora")
    void deveCriarItemDeListagemComEmpresaControladora() {
        var organizacao =
                criarOrganizacao();

        var empresaControladora =
                criarEmpresa(
                        10L,
                        organizacao,
                        null,
                        "Empresa Controladora"
                );

        var empresa =
                criarEmpresa(
                        2L,
                        organizacao,
                        empresaControladora,
                        "Empresa Controlada"
                );

        var lista =
                new ListaEmpresaRecord(empresa);

        assertThat(lista.idEmpresaControladora())
                .isEqualTo(10L);

        assertThat(lista.empresaControladora())
                .isEqualTo("Empresa Controladora");
    }

    @Test
    @DisplayName("Deve refletir status inativo no detalhe")
    void deveRefletirStatusInativoNoDetalhe() {
        var empresa = criarEmpresa(
                1L,
                "Empresa Exemplo"
        );

        empresa.inativar();

        var detalhe =
                new DetalheEmpresaRecord(empresa);

        assertThat(detalhe.status())
                .isEqualTo(StatusEnum.INATIVO);
    }

    @Test
    @DisplayName("Deve refletir status removido na listagem")
    void deveRefletirStatusRemovidoNaListagem() {
        var empresa = criarEmpresa(
                1L,
                "Empresa Exemplo"
        );

        empresa.remover(10L);

        var lista =
                new ListaEmpresaRecord(empresa);

        assertThat(lista.status())
                .isEqualTo(StatusEnum.REMOVIDO);
    }

    private EmpresaModel criarEmpresa(
            Long id,
            String nome
    ) {
        return criarEmpresa(
                id,
                criarOrganizacao(),
                null,
                nome
        );
    }

    private EmpresaModel criarEmpresa(
            Long id,
            OrganizacaoModel organizacao,
            EmpresaModel empresaControladora,
            String nome
    ) {
        var empresa = new EmpresaModel(
                organizacao,
                empresaControladora,
                new EmpresaRecord(
                        null,
                        nome,
                        nome + " Ltda",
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
                id
        );

        return empresa;
    }

    private OrganizacaoModel criarOrganizacao() {
        var organizacao =
                new OrganizacaoModel(
                        "Organizacao Principal"
                );

        ReflectionTestUtils.setField(
                organizacao,
                "id",
                1L
        );

        return organizacao;
    }
}