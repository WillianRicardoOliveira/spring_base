package com.empresa.erp.core.organizacao.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.model.UsuarioOrganizacaoModel;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.repository.UsuarioOrganizacaoRepository;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

@ExtendWith(MockitoExtension.class)
class ContextoOrganizacaoServiceTest {

    @Mock
    private ContextoOrganizacao contextoOrganizacao;

    @Mock
    private OrganizacaoRepository
            organizacaoRepository;

    @Mock
    private UsuarioOrganizacaoRepository
            usuarioOrganizacaoRepository;

    @Mock
    private UsuarioLogadoService
            usuarioLogadoService;

    @InjectMocks
    private ContextoOrganizacaoService service;

    @Test
    @DisplayName("Deve definir contexto para vínculo ativo")
    void deveDefinirContextoParaVinculoAtivo() {
        when(usuarioLogadoService.getId())
                .thenReturn(10L);

        when(organizacaoRepository.existsByIdAndStatus(
                20L,
                StatusEnum.ATIVO
        )).thenReturn(true);

        when(usuarioOrganizacaoRepository
                .existsByUsuarioIdAndOrganizacaoIdAndStatus(
                        10L,
                        20L,
                        StatusEnum.ATIVO
                )
        ).thenReturn(true);

        service.definir(20L);

        verify(contextoOrganizacao).definir(20L);
    }

    @Test
    @DisplayName("Não deve estender vínculo ativo para outra organização")
    void naoDeveEstenderVinculoAtivoParaOutraOrganizacao() {
        Long idUsuario = 10L;
        Long organizacaoComVinculo = 20L;
        Long organizacaoSemVinculo = 30L;

        when(usuarioLogadoService.getId()).thenReturn(idUsuario);
        when(organizacaoRepository.existsByIdAndStatus(
                organizacaoComVinculo, StatusEnum.ATIVO
        )).thenReturn(true);
        when(organizacaoRepository.existsByIdAndStatus(
                organizacaoSemVinculo, StatusEnum.ATIVO
        )).thenReturn(true);

        when(usuarioOrganizacaoRepository
                .existsByUsuarioIdAndOrganizacaoIdAndStatus(
                        idUsuario, organizacaoComVinculo, StatusEnum.ATIVO
                )
        ).thenReturn(true);
        when(usuarioOrganizacaoRepository
                .existsByUsuarioIdAndOrganizacaoIdAndStatus(
                        idUsuario, organizacaoSemVinculo, StatusEnum.ATIVO
                )
        ).thenReturn(false);

        service.definir(organizacaoComVinculo);
        verify(contextoOrganizacao).definir(organizacaoComVinculo);

        assertThatThrownBy(() -> service.definir(organizacaoSemVinculo))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Acesso negado.");

        verify(contextoOrganizacao, never()).definir(organizacaoSemVinculo);
    }

    @Test
    @DisplayName("Não deve aceitar organização nula")
    void naoDeveAceitarOrganizacaoNula() {
        assertThatThrownBy(() -> service.definir(null))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Organizacao invalida.");

        verifyNoInteractions(
                usuarioLogadoService,
                organizacaoRepository,
                usuarioOrganizacaoRepository,
                contextoOrganizacao
        );
    }

    @Test
    @DisplayName("Não deve aceitar organização igual a zero")
    void naoDeveAceitarOrganizacaoIgualAZero() {
        assertThatThrownBy(() -> service.definir(0L))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Organizacao invalida.");

        verifyNoInteractions(
                usuarioLogadoService,
                organizacaoRepository,
                usuarioOrganizacaoRepository,
                contextoOrganizacao
        );
    }

    @Test
    @DisplayName("Não deve aceitar organização negativa")
    void naoDeveAceitarOrganizacaoNegativa() {
        assertThatThrownBy(() -> service.definir(-1L))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Organizacao invalida.");

        verifyNoInteractions(
                usuarioLogadoService,
                organizacaoRepository,
                usuarioOrganizacaoRepository,
                contextoOrganizacao
        );
    }

    @Test
    @DisplayName("Não deve definir contexto para organização inativa")
    void naoDeveDefinirContextoParaOrganizacaoInativa() {
        when(usuarioLogadoService.getId())
                .thenReturn(10L);

        when(organizacaoRepository.existsByIdAndStatus(
                20L,
                StatusEnum.ATIVO
        )).thenReturn(false);

        assertThatThrownBy(() -> service.definir(20L))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Acesso negado.");

        verify(
                usuarioOrganizacaoRepository,
                never()
        ).existsByUsuarioIdAndOrganizacaoIdAndStatus(
                10L,
                20L,
                StatusEnum.ATIVO
        );

        verify(
                contextoOrganizacao,
                never()
        ).definir(20L);
    }

    @Test
    @DisplayName("Não deve definir contexto sem vínculo ativo")
    void naoDeveDefinirContextoSemVinculoAtivo() {
        when(usuarioLogadoService.getId())
                .thenReturn(10L);

        when(organizacaoRepository.existsByIdAndStatus(
                20L,
                StatusEnum.ATIVO
        )).thenReturn(true);

        when(usuarioOrganizacaoRepository
                .existsByUsuarioIdAndOrganizacaoIdAndStatus(
                        10L,
                        20L,
                        StatusEnum.ATIVO
                )
        ).thenReturn(false);

        assertThatThrownBy(() -> service.definir(20L))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Acesso negado.");

        verify(
                contextoOrganizacao,
                never()
        ).definir(20L);
    }

    @Test
    @DisplayName("Não deve reutilizar vínculo que deixou de estar ativo")
    void naoDeveReutilizarVinculoQueDeixouDeEstarAtivo() {
        Long idUsuario = 10L;
        Long idOrganizacao = 20L;

        when(usuarioLogadoService.getId()).thenReturn(idUsuario);
        when(organizacaoRepository.existsByIdAndStatus(
                idOrganizacao, StatusEnum.ATIVO
        )).thenReturn(true);

        when(usuarioOrganizacaoRepository
                .existsByUsuarioIdAndOrganizacaoIdAndStatus(
                        idUsuario, idOrganizacao, StatusEnum.ATIVO
                )
        ).thenReturn(true, false);

        service.definir(idOrganizacao);
        verify(contextoOrganizacao).definir(idOrganizacao);

        assertThatThrownBy(() -> service.definir(idOrganizacao))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Acesso negado.");

        verify(usuarioOrganizacaoRepository, org.mockito.Mockito.times(2))
                .existsByUsuarioIdAndOrganizacaoIdAndStatus(
                        idUsuario, idOrganizacao, StatusEnum.ATIVO
                );
        verify(contextoOrganizacao).definir(idOrganizacao);
    }

    @Test
    @DisplayName("Não deve reutilizar vínculo de outro usuário na mesma organização")
    void naoDeveReutilizarVinculoDeOutroUsuario() {
        Long usuarioComVinculo = 10L;
        Long usuarioSemVinculo = 11L;
        Long idOrganizacao = 20L;

        when(usuarioLogadoService.getId())
                .thenReturn(usuarioComVinculo, usuarioSemVinculo);
        when(organizacaoRepository.existsByIdAndStatus(
                idOrganizacao, StatusEnum.ATIVO
        )).thenReturn(true);

        when(usuarioOrganizacaoRepository
                .existsByUsuarioIdAndOrganizacaoIdAndStatus(
                        usuarioComVinculo, idOrganizacao, StatusEnum.ATIVO
                )
        ).thenReturn(true);
        when(usuarioOrganizacaoRepository
                .existsByUsuarioIdAndOrganizacaoIdAndStatus(
                        usuarioSemVinculo, idOrganizacao, StatusEnum.ATIVO
                )
        ).thenReturn(false);

        service.definir(idOrganizacao);
        verify(contextoOrganizacao).definir(idOrganizacao);

        assertThatThrownBy(() -> service.definir(idOrganizacao))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Acesso negado.");

        verify(usuarioOrganizacaoRepository)
                .existsByUsuarioIdAndOrganizacaoIdAndStatus(
                        usuarioSemVinculo, idOrganizacao, StatusEnum.ATIVO
                );
        org.mockito.Mockito.verifyNoMoreInteractions(contextoOrganizacao);
    }

    @Test
    @DisplayName("Não deve continuar sem usuário autenticado")
    void naoDeveContinuarSemUsuarioAutenticado() {
        when(usuarioLogadoService.getId())
                .thenThrow(
                        new ValidacaoException(
                                "Usuario nao autenticado."
                        )
                );

        assertThatThrownBy(() -> service.definir(20L))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Usuario nao autenticado.");

        verifyNoInteractions(
                organizacaoRepository,
                usuarioOrganizacaoRepository,
                contextoOrganizacao
        );
    }

    @Test
    @DisplayName("Deve revalidar organização e vínculo para escrita na ordem correta")
    void deveRevalidarOrganizacaoEVinculoParaEscritaNaOrdemCorreta() {
        Long idUsuario = 10L;
        Long idOrganizacao = 20L;

        var organizacao = mock(OrganizacaoModel.class);
        var vinculo = mock(UsuarioOrganizacaoModel.class);

        when(contextoOrganizacao.getIdOrganizacao())
                .thenReturn(idOrganizacao);

        when(usuarioLogadoService.getId())
                .thenReturn(idUsuario);

        when(organizacaoRepository
                .buscarPorIdEStatusComBloqueioCompartilhado(
                        idOrganizacao, StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(organizacao));

        when(usuarioOrganizacaoRepository
                .buscarPorUsuarioEOrganizacaoEStatusComBloqueioCompartilhado(
                        idUsuario, idOrganizacao, StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(vinculo));

        var resultado = service.revalidarOrganizacaoEVinculoParaEscrita();

        assertThat(resultado).isSameAs(organizacao);

        var ordem = inOrder(
                organizacaoRepository,
                usuarioOrganizacaoRepository
        );

        ordem.verify(organizacaoRepository)
                .buscarPorIdEStatusComBloqueioCompartilhado(
                        idOrganizacao, StatusEnum.ATIVO
                );

        ordem.verify(usuarioOrganizacaoRepository)
                .buscarPorUsuarioEOrganizacaoEStatusComBloqueioCompartilhado(
                        idUsuario, idOrganizacao, StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName("Não deve revalidar organização inativa para escrita")
    void naoDeveRevalidarOrganizacaoInativaParaEscrita() {
        Long idUsuario = 10L;
        Long idOrganizacao = 20L;

        when(contextoOrganizacao.getIdOrganizacao())
                .thenReturn(idOrganizacao);

        when(usuarioLogadoService.getId())
                .thenReturn(idUsuario);

        when(organizacaoRepository
                .buscarPorIdEStatusComBloqueioCompartilhado(
                        idOrganizacao, StatusEnum.ATIVO
                )
        ).thenReturn(Optional.empty());

        assertThatThrownBy(
                service::revalidarOrganizacaoEVinculoParaEscrita
        )
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Acesso negado.");

        verify(organizacaoRepository)
                .buscarPorIdEStatusComBloqueioCompartilhado(
                        idOrganizacao, StatusEnum.ATIVO
                );

        verifyNoInteractions(usuarioOrganizacaoRepository);
    }

    @Test
    @DisplayName("Não deve revalidar vínculo inativo para escrita")
    void naoDeveRevalidarVinculoInativoParaEscrita() {
        Long idUsuario = 10L;
        Long idOrganizacao = 20L;

        var organizacao = mock(OrganizacaoModel.class);

        when(contextoOrganizacao.getIdOrganizacao())
                .thenReturn(idOrganizacao);

        when(usuarioLogadoService.getId())
                .thenReturn(idUsuario);

        when(organizacaoRepository
                .buscarPorIdEStatusComBloqueioCompartilhado(
                        idOrganizacao, StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(organizacao));

        when(usuarioOrganizacaoRepository
                .buscarPorUsuarioEOrganizacaoEStatusComBloqueioCompartilhado(
                        idUsuario, idOrganizacao, StatusEnum.ATIVO
                )
        ).thenReturn(Optional.empty());

        assertThatThrownBy(
                service::revalidarOrganizacaoEVinculoParaEscrita
        )
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Acesso negado.");

        var ordem = inOrder(
                organizacaoRepository,
                usuarioOrganizacaoRepository
        );

        ordem.verify(organizacaoRepository)
                .buscarPorIdEStatusComBloqueioCompartilhado(
                        idOrganizacao, StatusEnum.ATIVO
                );

        ordem.verify(usuarioOrganizacaoRepository)
                .buscarPorUsuarioEOrganizacaoEStatusComBloqueioCompartilhado(
                        idUsuario, idOrganizacao, StatusEnum.ATIVO
                );
    }
}