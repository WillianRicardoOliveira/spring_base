package com.empresa.erp.domain.cadastro.produto.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;
import com.empresa.erp.domain.cadastro.produto.record.AtualizaProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.ProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoRepository;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;
import com.empresa.erp.domain.cadastro.unidademedida.service.UnidadeMedidaService;
import com.empresa.erp.domain.estoque.repository.MovimentoEstoqueRepository;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

/**
 * Verifica as regras e a orquestração do serviço com dependências simuladas.
 * Não comprova transações, auditoria JPA ou comportamento do MySQL.
 */
@ExtendWith(MockitoExtension.class)
class ProdutoServiceTest {

    @Mock ProdutoRepository repository;
    @Mock ProdutoSequenciaService sequenciaService;
    @Mock OrganizacaoRepository organizacaoRepository;
    @Mock ContextoOrganizacao contextoOrganizacao;
    @Mock UsuarioLogadoService usuarioLogadoService;
    @Mock UnidadeMedidaService unidadeMedidaService;
    @Mock MovimentoEstoqueRepository movimentosEstoque;
    @InjectMocks ProdutoService service;

    private final PageRequest pagina = PageRequest.of(0, 10);
    private ProdutoModel produto;
    private UnidadeMedidaModel unidadeMedida;

    @BeforeEach
    void preparar() {
        when(contextoOrganizacao.getIdOrganizacao()).thenReturn(7L);

        var organizacao = new OrganizacaoModel("Organizacao");
        ReflectionTestUtils.setField(organizacao, "id", 7L);
        unidadeMedida = criarUnidade(11L, organizacao);

        produto = new ProdutoModel(
                organizacao, 9007199254740993L, "Motor", null, unidadeMedida);
        ReflectionTestUtils.setField(produto, "id", 3L);
    }

    /**
     * Prepara uma unidade da fixture sem adicionar operações à produção.
     */
    private UnidadeMedidaModel criarUnidade(Long id, OrganizacaoModel organizacao) {
        var unidade = BeanUtils.instantiateClass(UnidadeMedidaModel.class);
        ReflectionTestUtils.setField(unidade, "id", id);
        ReflectionTestUtils.setField(unidade, "organizacao", organizacao);
        ReflectionTestUtils.setField(unidade, "codigo", "UN");
        ReflectionTestUtils.setField(unidade, "descricao", "Unidade");
        ReflectionTestUtils.setField(unidade, "status", StatusEnum.ATIVO);
        return unidade;
    }

    @Test
    void cadastrarUsaCodigoAutomaticoDaOrganizacao() {
        when(unidadeMedidaService.buscarParaAssociacao(11L)).thenReturn(unidadeMedida);
        when(sequenciaService.gerar(7L)).thenReturn(1L);
        when(organizacaoRepository.getReferenceById(7L)).thenReturn(produto.getOrganizacao());
        when(repository.save(any(ProdutoModel.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var criado = service.cadastrar(new ProdutoRecord("Motor", null, 11L));

        assertThat(criado.getCodigo()).isEqualTo(1L);
        assertThat(criado.getStatus()).isEqualTo(StatusEnum.ATIVO);
        assertThat(criado.getOrganizacao()).isSameAs(produto.getOrganizacao());
        assertThat(criado.getUnidadeMedida()).isSameAs(unidadeMedida);

        var ordem = inOrder(unidadeMedidaService, sequenciaService, repository);
        ordem.verify(unidadeMedidaService).buscarParaAssociacao(11L);
        ordem.verify(sequenciaService).gerar(7L);
        ordem.verify(repository).save(criado);
    }

    @Test
    void pesquisaEscapaCuringasEMantemFiltroOrganizacional() {
        when(repository.pesquisar(eq(7L), eq(StatusEnum.ATIVO), eq(null), eq("%a!%!_!!%"), eq(pagina)))
                .thenReturn(Page.empty());
        service.listar(pagina, "a%_!");
        verify(repository).pesquisar(7L, StatusEnum.ATIVO, null, "%a!%!_!!%", pagina);
    }

    @Test
    void pesquisaCodigoCurtoEExato() {
        when(repository.pesquisar(7L, StatusEnum.ATIVO, 1L, "%1%", pagina)).thenReturn(Page.empty());
        service.listar(pagina, "1");
        verify(repository).pesquisar(7L, StatusEnum.ATIVO, 1L, "%1%", pagina);
    }

    @Test
    void pesquisaNumeroAcimaDeLongContinuaPorNome() {
        String termo = "9223372036854775808";
        when(repository.pesquisar(7L, StatusEnum.ATIVO, null, "%" + termo + "%", pagina))
                .thenReturn(Page.empty());
        service.listar(pagina, termo);
        verify(repository).pesquisar(7L, StatusEnum.ATIVO, null, "%" + termo + "%", pagina);
    }

    @Test
    void listaSemFiltroSomenteAtivosDaOrganizacao() {
        when(repository.findAllByOrganizacaoIdAndStatus(7L, StatusEnum.ATIVO, pagina)).thenReturn(Page.empty());
        service.listar(pagina, " ");
        verify(repository).findAllByOrganizacaoIdAndStatus(7L, StatusEnum.ATIVO, pagina);
    }

    @Test
    void detalheNaoExponheProdutoDeOutraOrganizacao() {
        when(repository.findByIdAndOrganizacaoIdAndStatus(3L, 7L, StatusEnum.ATIVO)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.detalhar(3L)).isInstanceOf(ValidacaoException.class);
    }

    @Test
    void edicaoPreservaCodigoEPrecisaoNoContrato() {
        ReflectionTestUtils.setField(unidadeMedida, "status", StatusEnum.INATIVO);
        when(repository.buscarParaAtualizacao(3L, 7L, StatusEnum.ATIVO)).thenReturn(Optional.of(produto));
        var detalhe = service.atualizar(
                new AtualizaProdutoRecord(3L, "Motor novo", "Descricao", 11L));
        assertThat(detalhe.codigo()).isEqualTo("9007199254740993");
        assertThat(detalhe.nome()).isEqualTo("Motor novo");
        assertThat(detalhe.descricao()).isEqualTo("Descricao");
        assertThat(detalhe.unidadeMedida()).isEqualTo(11L);
        assertThat(produto.getCodigo()).isEqualTo(9007199254740993L);
        assertThat(produto.getUnidadeMedida()).isSameAs(unidadeMedida);
        assertThat(unidadeMedida.getStatus()).isEqualTo(StatusEnum.INATIVO);
        verifyNoInteractions(unidadeMedidaService);
        verify(repository).flush();
    }

    @Test
    void exclusaoLogicaRegistraResponsavelEPreservaCodigo() {
        when(repository.buscarParaAtualizacao(3L, 7L, StatusEnum.ATIVO)).thenReturn(Optional.of(produto));
        when(usuarioLogadoService.getId()).thenReturn(8L);
        service.excluir(3L);
        assertThat(produto.getStatus()).isEqualTo(StatusEnum.REMOVIDO);
        assertThat(produto.getRemovidoPor()).isEqualTo(8L);
        assertThat(produto.getRemovidoEm()).isNotNull();
        assertThat(produto.getCodigo()).isEqualTo(9007199254740993L);
    }

    @Test
    void cadastroComUnidadeRejeitadaNaoGeraCodigoNemSalva() {
        var rejeicao = new ValidacaoException(
                "Unidade de Medida indisponivel para associacao.");
        when(unidadeMedidaService.buscarParaAssociacao(12L)).thenThrow(rejeicao);

        assertThatThrownBy(() -> service.cadastrar(
                new ProdutoRecord("Motor", null, 12L)))
                .isSameAs(rejeicao);

        verifyNoInteractions(sequenciaService, organizacaoRepository, repository);
    }

    @Test
    void edicaoComTrocaAssociaUnidadeValidada() {
        var novaUnidade = criarUnidade(12L, produto.getOrganizacao());
        when(repository.buscarParaAtualizacao(3L, 7L, StatusEnum.ATIVO))
                .thenReturn(Optional.of(produto));
        when(unidadeMedidaService.buscarParaAssociacao(12L)).thenReturn(novaUnidade);

        var detalhe = service.atualizar(
                new AtualizaProdutoRecord(3L, "Motor novo", "Descricao", 12L));

        assertThat(produto.getUnidadeMedida()).isSameAs(novaUnidade);
        assertThat(detalhe.unidadeMedida()).isEqualTo(12L);
        assertThat(detalhe.codigoUnidadeMedida()).isEqualTo(novaUnidade.getCodigo());
        assertThat(detalhe.descricaoUnidadeMedida()).isEqualTo(novaUnidade.getDescricao());
        verify(unidadeMedidaService).buscarParaAssociacao(12L);
        verify(repository).flush();
    }

    @Test
    void recusaTrocaDeUnidadeQuandoProdutoTemMovimentacao() {
        when(repository.buscarParaAtualizacao(3L, 7L, StatusEnum.ATIVO))
                .thenReturn(Optional.of(produto));
        when(movimentosEstoque.existsByIdOrganizacaoAndIdProduto(7L, 3L)).thenReturn(true);

        assertThatThrownBy(() -> service.atualizar(new AtualizaProdutoRecord(3L, "Motor novo", null, 12L)))
                .isInstanceOf(ValidacaoException.class)
                .hasMessageContaining("apos movimentacao de estoque");

        assertThat(produto.getNome()).isEqualTo("Motor");
        assertThat(produto.getUnidadeMedida()).isSameAs(unidadeMedida);
        verifyNoInteractions(unidadeMedidaService);
        verify(repository, never()).flush();
    }

    @Test
    void edicaoComTrocaRejeitadaPreservaDadosESemFlush() {
        var rejeicao = new ValidacaoException(
                "Unidade de Medida indisponivel para associacao.");
        when(repository.buscarParaAtualizacao(3L, 7L, StatusEnum.ATIVO))
                .thenReturn(Optional.of(produto));
        when(unidadeMedidaService.buscarParaAssociacao(12L)).thenThrow(rejeicao);

        assertThatThrownBy(() -> service.atualizar(
                new AtualizaProdutoRecord(3L, "Motor novo", "Descricao", 12L)))
                .isSameAs(rejeicao);

        assertThat(produto.getNome()).isEqualTo("Motor");
        assertThat(produto.getDescricao()).isNull();
        assertThat(produto.getUnidadeMedida()).isSameAs(unidadeMedida);
        verify(repository, never()).flush();
    }
}
