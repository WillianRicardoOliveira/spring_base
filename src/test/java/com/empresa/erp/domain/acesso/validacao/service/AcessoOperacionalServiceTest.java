package com.empresa.erp.domain.acesso.validacao.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.usuarioEmpresa.model.UsuarioEmpresaModel;
import com.empresa.erp.domain.acesso.usuarioEmpresa.repository.UsuarioEmpresaRepository;
import com.empresa.erp.domain.acesso.usuarioEstabelecimento.repository.UsuarioEstabelecimentoRepository;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.model.UsuarioOrganizacaoModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.empresa.record.EmpresaRecord;
import com.empresa.erp.domain.configuracao.empresa.repository.EmpresaRepository;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.estabelecimento.model.TipoEstabelecimentoEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.record.EstabelecimentoRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;

@ExtendWith(MockitoExtension.class)
class AcessoOperacionalServiceTest {

    private static final Long ID_ORGANIZACAO = 1L;
    private static final Long ID_USUARIO = 7L;

    @Mock
    private ContextoOrganizacao contextoOrganizacao;

    @Mock
    private UsuarioLogadoService usuarioLogadoService;

    @Mock
    private EmpresaRepository empresaRepository;

    @Mock
    private EstabelecimentoRepository estabelecimentoRepository;

    @Mock
    private UsuarioEmpresaRepository usuarioEmpresaRepository;

    @Mock
    private UsuarioEstabelecimentoRepository
            usuarioEstabelecimentoRepository;

    @InjectMocks
    private AcessoOperacionalService service;

    @BeforeEach
    void setUp() {
        lenient()
                .when(contextoOrganizacao.getIdOrganizacao())
                .thenReturn(ID_ORGANIZACAO);

        lenient()
                .when(usuarioLogadoService.getId())
                .thenReturn(ID_USUARIO);
    }

    @Test
    @DisplayName("Deve validar empresa com acesso operacional")
    void deveValidarEmpresaComAcessoOperacional() {
        var empresa = criarEmpresa(2L);
        var usuarioEmpresa = criarUsuarioEmpresa(
                10L,
                empresa,
                false
        );

        when(empresaRepository.findByIdAndOrganizacaoIdAndStatus(
                2L,
                ID_ORGANIZACAO,
                StatusEnum.ATIVO
        )).thenReturn(Optional.of(empresa));

        when(usuarioEmpresaRepository.buscarAcessoOperacionalEmpresa(
                ID_USUARIO,
                ID_ORGANIZACAO,
                2L,
                StatusEnum.ATIVO
        )).thenReturn(Optional.of(usuarioEmpresa));

        var resultado = service.validarEmpresa(2L);

        assertThat(resultado)
                .isSameAs(empresa);
    }

    @Test
    @DisplayName("Deve bloquear empresa invalida")
    void deveBloquearEmpresaInvalida() {
        assertThatThrownBy(() -> service.validarEmpresa(null))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Empresa invalida.");

        verify(empresaRepository, never())
                .findByIdAndOrganizacaoIdAndStatus(
                        null,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName("Deve bloquear empresa inexistente ou fora da organizacao")
    void deveBloquearEmpresaInexistenteOuForaDaOrganizacao() {
        when(empresaRepository.findByIdAndOrganizacaoIdAndStatus(
                2L,
                ID_ORGANIZACAO,
                StatusEnum.ATIVO
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.validarEmpresa(2L))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Empresa nao encontrada ou removida.");

        verify(usuarioEmpresaRepository, never())
                .buscarAcessoOperacionalEmpresa(
                        ID_USUARIO,
                        ID_ORGANIZACAO,
                        2L,
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName("Deve bloquear usuario sem acesso a empresa")
    void deveBloquearUsuarioSemAcessoAEmpresa() {
        var empresa = criarEmpresa(2L);

        when(empresaRepository.findByIdAndOrganizacaoIdAndStatus(
                2L,
                ID_ORGANIZACAO,
                StatusEnum.ATIVO
        )).thenReturn(Optional.of(empresa));

        when(usuarioEmpresaRepository.buscarAcessoOperacionalEmpresa(
                ID_USUARIO,
                ID_ORGANIZACAO,
                2L,
                StatusEnum.ATIVO
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.validarEmpresa(2L))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Usuario sem acesso a empresa informada.");
    }

    @Test
    @DisplayName("Deve validar estabelecimento quando usuario acessa todos")
    void deveValidarEstabelecimentoQuandoUsuarioAcessaTodos() {
        var empresa = criarEmpresa(2L);
        var usuarioEmpresa = criarUsuarioEmpresa(
                10L,
                empresa,
                true
        );
        var estabelecimento = criarEstabelecimento(
                5L,
                empresa
        );

        prepararEmpresaEAcesso(
                empresa,
                usuarioEmpresa
        );

        when(estabelecimentoRepository
                .findByIdAndEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        5L,
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        var resultado = service.validarEstabelecimento(
                2L,
                5L
        );

        assertThat(resultado)
                .isSameAs(estabelecimento);

        verify(usuarioEstabelecimentoRepository, never())
                .existsByUsuarioEmpresaIdAndEstabelecimentoIdAndStatus(
                        10L,
                        5L,
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName("Deve validar estabelecimento com acesso especifico")
    void deveValidarEstabelecimentoComAcessoEspecifico() {
        var empresa = criarEmpresa(2L);
        var usuarioEmpresa = criarUsuarioEmpresa(
                10L,
                empresa,
                false
        );
        var estabelecimento = criarEstabelecimento(
                5L,
                empresa
        );

        prepararEmpresaEAcesso(
                empresa,
                usuarioEmpresa
        );

        when(estabelecimentoRepository
                .findByIdAndEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        5L,
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        when(usuarioEstabelecimentoRepository
                .existsByUsuarioEmpresaIdAndEstabelecimentoIdAndStatus(
                        10L,
                        5L,
                        StatusEnum.ATIVO
                )
        ).thenReturn(true);

        var resultado = service.validarEstabelecimento(
                2L,
                5L
        );

        assertThat(resultado)
                .isSameAs(estabelecimento);
    }

    @Test
    @DisplayName("Deve bloquear estabelecimento invalido")
    void deveBloquearEstabelecimentoInvalido() {
        assertThatThrownBy(() ->
                service.validarEstabelecimento(
                        2L,
                        null
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Estabelecimento invalido.");

        verify(empresaRepository, never())
                .findByIdAndOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName("Deve bloquear estabelecimento fora da empresa")
    void deveBloquearEstabelecimentoForaDaEmpresa() {
        var empresa = criarEmpresa(2L);
        var usuarioEmpresa = criarUsuarioEmpresa(
                10L,
                empresa,
                true
        );

        prepararEmpresaEAcesso(
                empresa,
                usuarioEmpresa
        );

        when(estabelecimentoRepository
                .findByIdAndEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        5L,
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.validarEstabelecimento(
                        2L,
                        5L
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Estabelecimento nao encontrado ou removido.");
    }

    @Test
    @DisplayName("Deve bloquear usuario sem acesso ao estabelecimento")
    void deveBloquearUsuarioSemAcessoAoEstabelecimento() {
        var empresa = criarEmpresa(2L);
        var usuarioEmpresa = criarUsuarioEmpresa(
                10L,
                empresa,
                false
        );
        var estabelecimento = criarEstabelecimento(
                5L,
                empresa
        );

        prepararEmpresaEAcesso(
                empresa,
                usuarioEmpresa
        );

        when(estabelecimentoRepository
                .findByIdAndEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        5L,
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        when(usuarioEstabelecimentoRepository
                .existsByUsuarioEmpresaIdAndEstabelecimentoIdAndStatus(
                        10L,
                        5L,
                        StatusEnum.ATIVO
                )
        ).thenReturn(false);

        assertThatThrownBy(() ->
                service.validarEstabelecimento(
                        2L,
                        5L
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Usuario sem acesso ao estabelecimento informado."
                );
    }

    private void prepararEmpresaEAcesso(
            EmpresaModel empresa,
            UsuarioEmpresaModel usuarioEmpresa
    ) {
        when(empresaRepository.findByIdAndOrganizacaoIdAndStatus(
                empresa.getId(),
                ID_ORGANIZACAO,
                StatusEnum.ATIVO
        )).thenReturn(Optional.of(empresa));

        when(usuarioEmpresaRepository.buscarAcessoOperacionalEmpresa(
                ID_USUARIO,
                ID_ORGANIZACAO,
                empresa.getId(),
                StatusEnum.ATIVO
        )).thenReturn(Optional.of(usuarioEmpresa));
    }

    private EmpresaModel criarEmpresa(Long id) {
        var organizacao =
                new OrganizacaoModel(
                        "Organizacao Principal"
                );

        ReflectionTestUtils.setField(
                organizacao,
                "id",
                ID_ORGANIZACAO
        );

        var empresa =
                new EmpresaModel(
                        organizacao,
                        null,
                        new EmpresaRecord(
                                null,
                                "Empresa Exemplo",
                                "Empresa Exemplo Ltda",
                                "BR",
                                TipoDocumentoFiscalEnum.CNPJ,
                                "12345678000199",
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

    private UsuarioEmpresaModel criarUsuarioEmpresa(
            Long id,
            EmpresaModel empresa,
            Boolean todosEstabelecimentos
    ) {
        var usuario =
                new UsuarioModel(
                        new UsuarioRecord(
                                "usuario@teste.com",
                                "123456"
                        ),
                        "senha-criptografada"
                );

        ReflectionTestUtils.setField(
                usuario,
                "id",
                ID_USUARIO
        );

        var usuarioOrganizacao =
                new UsuarioOrganizacaoModel(
                        usuario,
                        empresa.getOrganizacao()
                );

        ReflectionTestUtils.setField(
                usuarioOrganizacao,
                "id",
                20L
        );

        var usuarioEmpresa =
                new UsuarioEmpresaModel(
                        usuarioOrganizacao,
                        empresa,
                        todosEstabelecimentos
                );

        ReflectionTestUtils.setField(
                usuarioEmpresa,
                "id",
                id
        );

        return usuarioEmpresa;
    }

    private EstabelecimentoModel criarEstabelecimento(
            Long id,
            EmpresaModel empresa
    ) {
        var estabelecimento =
                new EstabelecimentoModel(
                        empresa,
                        new EstabelecimentoRecord(
                                empresa.getId(),
                                "Matriz",
                                TipoEstabelecimentoEnum.MATRIZ,
                                "BR",
                                TipoDocumentoFiscalEnum.CNPJ,
                                "12345678000199",
                                null,
                                null
                        )
                );

        ReflectionTestUtils.setField(
                estabelecimento,
                "id",
                id
        );

        return estabelecimento;
    }
}