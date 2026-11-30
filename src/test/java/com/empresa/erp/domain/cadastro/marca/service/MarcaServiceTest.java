package com.empresa.erp.domain.cadastro.marca.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.marca.model.MarcaModel;
import com.empresa.erp.domain.cadastro.marca.record.AtualizaMarcaRecord;
import com.empresa.erp.domain.cadastro.marca.record.MarcaRecord;
import com.empresa.erp.domain.cadastro.marca.repository.MarcaRepository;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

/**
 * Verifica as regras do serviço sem comprovar persistência ou transações.
 */
@ExtendWith(MockitoExtension.class)
class MarcaServiceTest {

    @Mock
    MarcaRepository repository;

    @Mock
    OrganizacaoRepository organizacaoRepository;

    @Mock
    ContextoOrganizacao contextoOrganizacao;

    @Mock
    UsuarioLogadoService usuarioLogadoService;

    @InjectMocks
    MarcaService service;

    @Test
    void cadastrarRejeitaNomeReservadoNaOrganizacaoSemPersistir() {
        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.contarNomesReservados(7L, "Marca existente", null))
                .thenReturn(1L);

        assertThatThrownBy(() -> service.cadastrar(new MarcaRecord("Marca existente")))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Ja existe uma marca com este nome na organizacao.");

        verify(repository, never()).saveAndFlush(any(MarcaModel.class));
    }

    @Test
    void atualizarRejeitaMarcaNaoEncontradaNaOrganizacaoAtual() {
        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.buscarParaAtualizacao(3L, 7L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.atualizar(new AtualizaMarcaRecord(3L, "Marca atualizada")))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Marca nao encontrada.");

        verify(repository).buscarParaAtualizacao(3L, 7L);
        verify(repository, never()).flush();
    }

    @Test
    void inativarMarcaAtivaRetornaSituacaoAtualizadaEPreservaIdentificacao() {
        var marca = new MarcaModel(new OrganizacaoModel("Organizacao"), "Marca existente");
        ReflectionTestUtils.setField(marca, "id", 3L);

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.buscarParaAtualizacao(3L, 7L)).thenReturn(Optional.of(marca));

        var resultado = service.inativar(3L);

        assertThat(resultado.id()).isEqualTo(3L);
        assertThat(resultado.nome()).isEqualTo("Marca existente");
        assertThat(resultado.status()).isEqualTo(StatusEnum.INATIVO);
    }

    @ParameterizedTest
    @EnumSource(value = StatusEnum.class, names = {"INATIVO", "REMOVIDO"})
    void inativarRejeitaMarcaQueNaoEstaAtiva(StatusEnum status) {
        var marca = new MarcaModel(new OrganizacaoModel("Organizacao"), "Marca existente");
        ReflectionTestUtils.setField(marca, "id", 3L);
        ReflectionTestUtils.setField(marca, "status", status);

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.buscarParaAtualizacao(3L, 7L)).thenReturn(Optional.of(marca));

        assertThatThrownBy(() -> service.inativar(3L))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Somente marcas ativas podem ser inativadas.");

        assertThat(marca.getStatus()).isEqualTo(status);
        verify(repository, never()).flush();
    }

    @Test
    void reativarMarcaInativaRetornaSituacaoAtualizadaEPreservaIdentificacao() {
        var marca = new MarcaModel(new OrganizacaoModel("Organizacao"), "Marca existente");
        ReflectionTestUtils.setField(marca, "id", 3L);
        marca.inativar();

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.buscarParaAtualizacao(3L, 7L)).thenReturn(Optional.of(marca));

        var resultado = service.reativar(3L);

        assertThat(resultado.id()).isEqualTo(3L);
        assertThat(resultado.nome()).isEqualTo("Marca existente");
        assertThat(resultado.status()).isEqualTo(StatusEnum.ATIVO);
    }

    @ParameterizedTest
    @EnumSource(value = StatusEnum.class, names = {"ATIVO", "REMOVIDO"})
    void reativarRejeitaMarcaQueNaoEstaInativa(StatusEnum status) {
        var marca = new MarcaModel(new OrganizacaoModel("Organizacao"), "Marca existente");
        ReflectionTestUtils.setField(marca, "id", 3L);
        ReflectionTestUtils.setField(marca, "status", status);

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.buscarParaAtualizacao(3L, 7L)).thenReturn(Optional.of(marca));

        assertThatThrownBy(() -> service.reativar(3L))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Somente marcas inativas podem ser reativadas.");

        assertThat(marca.getStatus()).isEqualTo(status);
        verify(repository, never()).flush();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Marca existente", "Marca atualizada"})
    void atualizarDesconsideraProprioRegistroEPreservaIdentificacaoESituacao(String nome) {
        var marca = new MarcaModel(new OrganizacaoModel("Organizacao"), "Marca existente");
        ReflectionTestUtils.setField(marca, "id", 3L);
        marca.inativar();

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.buscarParaAtualizacao(3L, 7L)).thenReturn(Optional.of(marca));
        when(repository.contarNomesReservados(7L, nome, 3L)).thenReturn(0L);

        var resultado = service.atualizar(new AtualizaMarcaRecord(3L, nome));

        verify(repository).contarNomesReservados(7L, nome, 3L);
        assertThat(resultado.id()).isEqualTo(3L);
        assertThat(resultado.nome()).isEqualTo(nome);
        assertThat(resultado.status()).isEqualTo(StatusEnum.INATIVO);
    }

    @Test
    void atualizarRejeitaNomeReservadoSemAlterarMarca() {
        var marca = new MarcaModel(new OrganizacaoModel("Organizacao"), "Marca original");
        ReflectionTestUtils.setField(marca, "id", 3L);

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.buscarParaAtualizacao(3L, 7L)).thenReturn(Optional.of(marca));
        when(repository.contarNomesReservados(7L, "Outra marca", 3L)).thenReturn(1L);

        assertThatThrownBy(() -> service.atualizar(new AtualizaMarcaRecord(3L, "Outra marca")))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Ja existe uma marca com este nome na organizacao.");

        assertThat(marca.getNome()).isEqualTo("Marca original");
        assertThat(marca.getStatus()).isEqualTo(StatusEnum.ATIVO);
        verify(repository, never()).flush();
    }

    @Test
    void cadastrarCriaMarcaAtivaNaOrganizacaoAtual() {
        var organizacao = new OrganizacaoModel("Organizacao");
        ReflectionTestUtils.setField(organizacao, "id", 7L);

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.contarNomesReservados(7L, "Marca nova", null)).thenReturn(0L);
        when(organizacaoRepository.getReferenceById(7L)).thenReturn(organizacao);
        when(repository.saveAndFlush(any(MarcaModel.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var resultado = service.cadastrar(new MarcaRecord("Marca nova"));

        var captor = ArgumentCaptor.forClass(MarcaModel.class);
        verify(repository).saveAndFlush(captor.capture());

        assertThat(captor.getValue().getOrganizacao()).isSameAs(organizacao);
        assertThat(resultado.nome()).isEqualTo("Marca nova");
        assertThat(resultado.status()).isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    void pesquisarPreparaFiltroLiteralNaOrganizacaoAtual() {
        var paginacao = PageRequest.of(0, 10);

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.pesquisar(7L, StatusEnum.ATIVO, "%a!%!_!!%", paginacao))
                .thenReturn(Page.empty(paginacao));

        service.listar(paginacao, " a%_! ", StatusEnum.ATIVO);

        verify(repository).pesquisar(7L, StatusEnum.ATIVO, "%a!%!_!!%", paginacao);
    }

    @Test
    void listarOpcoesConsultaSomenteMarcasAtivasDaOrganizacaoAtual() {
        var marca = new MarcaModel(new OrganizacaoModel("Organizacao"), "Marca disponivel");
        ReflectionTestUtils.setField(marca, "id", 3L);

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.findAllByOrganizacaoIdAndStatus(7L, StatusEnum.ATIVO))
                .thenReturn(List.of(marca));

        var resultado = service.listarOpcoes();

        verify(repository).findAllByOrganizacaoIdAndStatus(7L, StatusEnum.ATIVO);
        assertThat(resultado).hasSize(1);
        assertThat(resultado.get(0).id()).isEqualTo(3L);
        assertThat(resultado.get(0).nome()).isEqualTo("Marca disponivel");
        assertThat(resultado.get(0).status()).isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    void excluirRegistraUsuarioAutenticadoNaRemocaoLogica() {
        var marca = new MarcaModel(new OrganizacaoModel("Organizacao"), "Marca existente");
        ReflectionTestUtils.setField(marca, "id", 3L);

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.buscarParaAtualizacao(3L, 7L)).thenReturn(Optional.of(marca));
        when(usuarioLogadoService.getId()).thenReturn(10L);

        service.excluir(3L);

        assertThat(marca.getId()).isEqualTo(3L);
        assertThat(marca.getNome()).isEqualTo("Marca existente");
        assertThat(marca.getStatus()).isEqualTo(StatusEnum.REMOVIDO);
        assertThat(marca.getRemovidoPor()).isEqualTo(10L);
        assertThat(marca.getRemovidoEm()).isNotNull();
    }

    @Test
    void atualizarRejeitaMarcaRemovidaEPreservaDadosEAuditoria() {
        var marca = new MarcaModel(new OrganizacaoModel("Organizacao"), "Marca original");
        ReflectionTestUtils.setField(marca, "id", 3L);
        marca.remover(10L);
        var removidoEm = marca.getRemovidoEm();

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.buscarParaAtualizacao(3L, 7L)).thenReturn(Optional.of(marca));

        assertThatThrownBy(() -> service.atualizar(new AtualizaMarcaRecord(3L, "Marca atualizada")))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Marcas removidas nao podem ser alteradas.");

        assertThat(marca.getNome()).isEqualTo("Marca original");
        assertThat(marca.getStatus()).isEqualTo(StatusEnum.REMOVIDO);
        assertThat(marca.getRemovidoPor()).isEqualTo(10L);
        assertThat(marca.getRemovidoEm()).isEqualTo(removidoEm);
        verify(repository, never()).flush();
    }

    @Test
    void excluirRejeitaMarcaRemovidaEPreservaDadosEAuditoria() {
        var marca = new MarcaModel(new OrganizacaoModel("Organizacao"), "Marca original");
        ReflectionTestUtils.setField(marca, "id", 3L);
        marca.remover(10L);
        var removidoEm = marca.getRemovidoEm();

        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);
        when(repository.buscarParaAtualizacao(3L, 7L)).thenReturn(Optional.of(marca));

        assertThatThrownBy(() -> service.excluir(3L))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Marca ja removida.");

        assertThat(marca.getNome()).isEqualTo("Marca original");
        assertThat(marca.getStatus()).isEqualTo(StatusEnum.REMOVIDO);
        assertThat(marca.getRemovidoPor()).isEqualTo(10L);
        assertThat(marca.getRemovidoEm()).isEqualTo(removidoEm);
        verify(usuarioLogadoService, never()).getId();
    }
}
