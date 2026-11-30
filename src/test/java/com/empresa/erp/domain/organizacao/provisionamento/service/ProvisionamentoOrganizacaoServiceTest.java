package com.empresa.erp.domain.organizacao.provisionamento.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.repository.PermissaoAbrangenciaRepository;
import com.empresa.erp.domain.acesso.perfil.model.PerfilModel;
import com.empresa.erp.domain.acesso.perfil.model.TipoPerfilSistemaEnum;
import com.empresa.erp.domain.acesso.perfil.repository.PerfilRepository;
import com.empresa.erp.domain.acesso.perfilPermissao.model.PerfilPermissaoModel;
import com.empresa.erp.domain.acesso.perfilPermissao.repository.PerfilPermissaoRepository;
import com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum;
import com.empresa.erp.domain.acesso.permissao.model.PermissaoModel;
import com.empresa.erp.domain.acesso.permissao.repository.PermissaoRepository;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.model.UsuarioOrganizacaoModel;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.repository.UsuarioOrganizacaoRepository;
import com.empresa.erp.domain.acesso.usuarioPerfil.model.UsuarioPerfilModel;
import com.empresa.erp.domain.acesso.usuarioPerfil.repository.UsuarioPerfilRepository;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

@ExtendWith(MockitoExtension.class)
class ProvisionamentoOrganizacaoServiceTest {

    private static final Long ID_ORGANIZACAO = 100L;
    private static final Long ID_PERFIL = 200L;
    private static final Long ID_USUARIO_ORGANIZACAO = 300L;

    @Mock
    private OrganizacaoRepository organizacaoRepository;

    @Mock
    private UsuarioOrganizacaoRepository usuarioOrganizacaoRepository;

    @Mock
    private PerfilRepository perfilRepository;

    @Mock
    private PermissaoRepository permissaoRepository;

    @Mock
    private PerfilPermissaoRepository perfilPermissaoRepository;

    @Mock
    private UsuarioPerfilRepository usuarioPerfilRepository;

    @Mock
    private PermissaoAbrangenciaRepository permissaoAbrangenciaRepository;

    @Test
    @DisplayName(
            "Deve provisionar organização com administrador e permissões"
    )
    void deveProvisionarOrganizacaoComAdministradorEPermissoes() {
        var administrador = criarUsuario(10L, StatusEnum.ATIVO);
        var permissaoA = mock(PermissaoModel.class);
        var permissaoB = mock(PermissaoModel.class);

        configurarPermissoes(List.of(permissaoA, permissaoB));
        configurarPersistencia();

        when(permissaoAbrangenciaRepository
                .listarPermissoesIncompativeisDoPerfil(
                        ID_PERFIL,
                        ID_ORGANIZACAO,
                        "ORGANIZACAO",
                        EscopoPermissaoEnum.ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(List.of());

        var resultado = criarService().provisionar(
                "  Organização   Principal  ",
                administrador
        );

        assertThat(resultado.getNome())
                .isEqualTo("Organização Principal");
        assertThat(resultado.getStatus())
                .isEqualTo(StatusEnum.ATIVO);
        assertThat(resultado.getId())
                .isEqualTo(ID_ORGANIZACAO);

        var organizacaoCaptor =
                ArgumentCaptor.forClass(OrganizacaoModel.class);

        verify(organizacaoRepository)
                .save(organizacaoCaptor.capture());

        var organizacao = organizacaoCaptor.getValue();

        assertThat(organizacao).isSameAs(resultado);

        var vinculoCaptor =
                ArgumentCaptor.forClass(UsuarioOrganizacaoModel.class);

        verify(usuarioOrganizacaoRepository)
                .save(vinculoCaptor.capture());

        var vinculoOrganizacao = vinculoCaptor.getValue();

        assertThat(vinculoOrganizacao.getUsuario())
                .isSameAs(administrador);
        assertThat(vinculoOrganizacao.getOrganizacao())
                .isSameAs(organizacao);
        assertThat(vinculoOrganizacao.getStatus())
                .isEqualTo(StatusEnum.ATIVO);

        var perfilCaptor =
                ArgumentCaptor.forClass(PerfilModel.class);

        verify(perfilRepository).save(perfilCaptor.capture());

        var perfilAdministrador = perfilCaptor.getValue();

        assertThat(perfilAdministrador.getOrganizacao())
                .isSameAs(organizacao);
        assertThat(perfilAdministrador.getNome())
                .isEqualTo("Administrador");
        assertThat(perfilAdministrador.getDescricao())
                .isEqualTo("Perfil com acesso total a organizacao");
        assertThat(perfilAdministrador.getTipoSistema())
                .isEqualTo(TipoPerfilSistemaEnum.ADMINISTRADOR);
        assertThat(perfilAdministrador.getStatus())
                .isEqualTo(StatusEnum.ATIVO);
        assertThat(perfilAdministrador.isSistema()).isTrue();
        assertThat(perfilAdministrador.isAdministradorSistema()).isTrue();

        @SuppressWarnings("unchecked")
        var permissoesCaptor =
                (ArgumentCaptor<List<PerfilPermissaoModel>>)
                        (ArgumentCaptor<?>)
                                ArgumentCaptor.forClass(List.class);

        verify(perfilPermissaoRepository)
                .saveAll(permissoesCaptor.capture());

        var vinculosPermissao = permissoesCaptor.getValue();

        assertThat(vinculosPermissao).hasSize(2);
        assertThat(vinculosPermissao).allSatisfy(vinculo -> {
            assertThat(vinculo.getPerfil())
                    .isSameAs(perfilAdministrador);
            assertThat(vinculo.getStatus())
                    .isEqualTo(StatusEnum.ATIVO);
        });

        assertThat(vinculosPermissao)
                .extracting(PerfilPermissaoModel::getPermissao)
                .containsExactly(permissaoA, permissaoB);

        var usuarioPerfilCaptor =
                ArgumentCaptor.forClass(UsuarioPerfilModel.class);

        var ordem = inOrder(
                permissaoAbrangenciaRepository,
                usuarioPerfilRepository
        );

        ordem.verify(permissaoAbrangenciaRepository)
                .listarPermissoesIncompativeisDoPerfil(
                        ID_PERFIL,
                        ID_ORGANIZACAO,
                        "ORGANIZACAO",
                        EscopoPermissaoEnum.ORGANIZACAO,
                        StatusEnum.ATIVO
                );

        ordem.verify(usuarioPerfilRepository)
                .save(usuarioPerfilCaptor.capture());

        var usuarioPerfil = usuarioPerfilCaptor.getValue();

        assertThat(usuarioPerfil.getUsuarioOrganizacao())
                .isSameAs(vinculoOrganizacao);
        assertThat(usuarioPerfil.getPerfil())
                .isSameAs(perfilAdministrador);
        assertThat(usuarioPerfil.getStatus())
                .isEqualTo(StatusEnum.ATIVO);
        assertThat(usuarioPerfil.getTipoAbrangencia())
                .isEqualTo("ORGANIZACAO");
        assertThat(usuarioPerfil.getIdAlvoAbrangencia())
                .isEqualTo(ID_ORGANIZACAO);

        verify(permissaoRepository)
                .findAllBySistemaTrueAndEscopoAndStatusOrderByIdAsc(
                        EscopoPermissaoEnum.ORGANIZACAO,
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName(
            "Não deve vincular administrador com permissões incompatíveis"
    )
    void naoDeveVincularAdministradorComPermissoesIncompativeis() {
        var administrador = criarUsuario(10L, StatusEnum.ATIVO);
        var permissao = mock(PermissaoModel.class);

        configurarPermissoes(List.of(permissao));
        configurarPersistencia();

        when(permissaoAbrangenciaRepository
                .listarPermissoesIncompativeisDoPerfil(
                        ID_PERFIL,
                        ID_ORGANIZACAO,
                        "ORGANIZACAO",
                        EscopoPermissaoEnum.ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(List.of("PERMISSAO_INCOMPATIVEL"));

        assertThatThrownBy(() ->
                criarService().provisionar(
                        "Organização Principal",
                        administrador
                )
        )
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(
                        "Provisionamento da organizacao "
                                + "nao pode continuar: "
                                + "o perfil administrador possui "
                                + "permissoes incompativeis com "
                                + "a abrangencia organizacional."
                );

        verifyNoInteractions(usuarioPerfilRepository);
    }

    @Test
    @DisplayName(
            "Não deve provisionar sem permissões organizacionais"
    )
    void naoDeveProvisionarSemPermissoesOrganizacionais() {
        var administrador = criarUsuario(10L, StatusEnum.ATIVO);

        configurarPermissoes(List.of());

        assertThatThrownBy(() ->
                criarService().provisionar(
                        "Organização Principal",
                        administrador
                )
        )
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(
                        "Provisionamento da organizacao "
                                + "nao pode continuar: "
                                + "nenhuma permissao ativa "
                                + "do sistema foi encontrada."
                );

        verifyNoInteractions(
                organizacaoRepository,
                usuarioOrganizacaoRepository,
                perfilRepository,
                perfilPermissaoRepository,
                usuarioPerfilRepository,
                permissaoAbrangenciaRepository
        );
    }

    @Test
    @DisplayName("Não deve provisionar organização sem nome")
    void naoDeveProvisionarOrganizacaoSemNome() {
        var administrador = criarUsuario(10L, StatusEnum.ATIVO);

        assertThatThrownBy(() ->
                criarService().provisionar("   ", administrador)
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Nome da organizacao obrigatorio.");

        verificarNenhumaPersistencia();
    }

    @Test
    @DisplayName("Não deve provisionar sem administrador")
    void naoDeveProvisionarSemAdministrador() {
        verificarAdministradorInvalido(null);
    }

    @Test
    @DisplayName("Não deve provisionar com administrador sem ID")
    void naoDeveProvisionarComAdministradorSemId() {
        verificarAdministradorInvalido(
                criarUsuario(null, StatusEnum.ATIVO)
        );
    }

    @Test
    @DisplayName("Não deve provisionar com administrador inativo")
    void naoDeveProvisionarComAdministradorInativo() {
        verificarAdministradorInvalido(
                criarUsuario(10L, StatusEnum.INATIVO)
        );
    }

    @Test
    @DisplayName("Não deve provisionar com administrador removido")
    void naoDeveProvisionarComAdministradorRemovido() {
        verificarAdministradorInvalido(
                criarUsuario(10L, StatusEnum.REMOVIDO)
        );
    }

    private void configurarPermissoes(
            List<PermissaoModel> permissoes
    ) {
        when(permissaoRepository
                .findAllBySistemaTrueAndEscopoAndStatusOrderByIdAsc(
                        EscopoPermissaoEnum.ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(permissoes);
    }

    private void configurarPersistencia() {
        when(organizacaoRepository.save(
                any(OrganizacaoModel.class)
        )).thenAnswer(invocacao -> {
            OrganizacaoModel organizacao =
                    invocacao.getArgument(0);

            ReflectionTestUtils.setField(
                    organizacao,
                    "id",
                    ID_ORGANIZACAO
            );

            return organizacao;
        });

        when(usuarioOrganizacaoRepository.save(
                any(UsuarioOrganizacaoModel.class)
        )).thenAnswer(invocacao -> {
            UsuarioOrganizacaoModel vinculo =
                    invocacao.getArgument(0);

            ReflectionTestUtils.setField(
                    vinculo,
                    "id",
                    ID_USUARIO_ORGANIZACAO
            );

            return vinculo;
        });

        when(perfilRepository.save(
                any(PerfilModel.class)
        )).thenAnswer(invocacao -> {
            PerfilModel perfil = invocacao.getArgument(0);

            ReflectionTestUtils.setField(
                    perfil,
                    "id",
                    ID_PERFIL
            );

            return perfil;
        });
    }

    private void verificarAdministradorInvalido(
            UsuarioModel administrador
    ) {
        assertThatThrownBy(() ->
                criarService().provisionar(
                        "Organização Principal",
                        administrador
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Administrador da organizacao invalido."
                );

        verificarNenhumaPersistencia();
    }

    private ProvisionamentoOrganizacaoService criarService() {
        return new ProvisionamentoOrganizacaoService(
                organizacaoRepository,
                usuarioOrganizacaoRepository,
                perfilRepository,
                permissaoRepository,
                perfilPermissaoRepository,
                usuarioPerfilRepository,
                permissaoAbrangenciaRepository
        );
    }

    private UsuarioModel criarUsuario(
            Long id,
            StatusEnum status
    ) {
        return new UsuarioModel(
                id,
                "admin@teste.com",
                "senha-criptografada",
                status
        );
    }

    private void verificarNenhumaPersistencia() {
        verifyNoInteractions(
                permissaoRepository,
                organizacaoRepository,
                usuarioOrganizacaoRepository,
                perfilRepository,
                perfilPermissaoRepository,
                usuarioPerfilRepository,
                permissaoAbrangenciaRepository
        );
    }
}