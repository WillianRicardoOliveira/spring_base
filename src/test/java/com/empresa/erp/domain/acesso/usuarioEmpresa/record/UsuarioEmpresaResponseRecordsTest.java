package com.empresa.erp.domain.acesso.usuarioEmpresa.record;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.domain.acesso.usuarioEmpresa.model.UsuarioEmpresaModel;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.model.UsuarioOrganizacaoModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.empresa.record.EmpresaRecord;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;

class UsuarioEmpresaResponseRecordsTest {

    @Test
    @DisplayName("Deve criar detalhe a partir do model")
    void deveCriarDetalheAPartirDoModel() {
        var usuarioEmpresa = criarUsuarioEmpresa();

        var detalhe = new DetalheUsuarioEmpresaRecord(
                usuarioEmpresa
        );

        assertThat(detalhe.id())
                .isEqualTo(3L);

        assertThat(detalhe.idUsuario())
                .isEqualTo(1L);

        assertThat(detalhe.usuario())
                .isEqualTo("usuario@teste.com");

        assertThat(detalhe.idEmpresa())
                .isEqualTo(2L);

        assertThat(detalhe.empresa())
                .isEqualTo("Empresa Exemplo");

        assertThat(detalhe.todosEstabelecimentos())
                .isTrue();

        assertThat(detalhe.status())
                .isEqualTo(StatusEnum.ATIVO);

        assertThat(detalhe.auditoria())
                .isNotNull();
    }

    @Test
    @DisplayName("Deve criar item de listagem a partir do model")
    void deveCriarItemDeListagemAPartirDoModel() {
        var usuarioEmpresa = criarUsuarioEmpresa();

        var lista = new ListaUsuarioEmpresaRecord(
                usuarioEmpresa
        );

        assertThat(lista.id())
                .isEqualTo(3L);

        assertThat(lista.idUsuario())
                .isEqualTo(1L);

        assertThat(lista.usuario())
                .isEqualTo("usuario@teste.com");

        assertThat(lista.idEmpresa())
                .isEqualTo(2L);

        assertThat(lista.empresa())
                .isEqualTo("Empresa Exemplo");

        assertThat(lista.todosEstabelecimentos())
                .isTrue();

        assertThat(lista.status())
                .isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Deve refletir status inativo")
    void deveRefletirStatusInativo() {
        var usuarioEmpresa = criarUsuarioEmpresa();

        usuarioEmpresa.inativar();

        var detalhe = new DetalheUsuarioEmpresaRecord(
                usuarioEmpresa
        );

        assertThat(detalhe.status())
                .isEqualTo(StatusEnum.INATIVO);
    }

    private UsuarioEmpresaModel criarUsuarioEmpresa() {
        var usuario = new UsuarioModel(
                new UsuarioRecord(
                        "usuario@teste.com",
                        "123456"
                ),
                "senha-criptografada"
        );

        ReflectionTestUtils.setField(
                usuario,
                "id",
                1L
        );

        var organizacao =
                new OrganizacaoModel(
                        "Organizacao Principal"
                );

        ReflectionTestUtils.setField(
                organizacao,
                "id",
                1L
        );

        var usuarioOrganizacao =
                new UsuarioOrganizacaoModel(
                        usuario,
                        organizacao
                );

        ReflectionTestUtils.setField(
                usuarioOrganizacao,
                "id",
                10L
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
                2L
        );

        var usuarioEmpresa =
                new UsuarioEmpresaModel(
                        usuarioOrganizacao,
                        empresa,
                        true
                );

        ReflectionTestUtils.setField(
                usuarioEmpresa,
                "id",
                3L
        );

        return usuarioEmpresa;
    }
}