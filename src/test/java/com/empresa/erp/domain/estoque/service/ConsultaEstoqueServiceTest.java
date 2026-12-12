package com.empresa.erp.domain.estoque.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.abrangencia.service.AutorizacaoAbrangenciaService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoRepository;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;
import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel;
import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel.Tipo;
import com.empresa.erp.domain.estoque.repository.MovimentoEstoqueRepository;

@ExtendWith(MockitoExtension.class)
class ConsultaEstoqueServiceTest {

    private static final long ORGANIZACAO = 11L;
    private static final long ESTABELECIMENTO = 12L;
    private static final long PRODUTO = 13L;
    private static final long UNIDADE = 14L;
    private static final String PERMISSAO = "ESTOQUE_CONSULTAR";
    private static final ReferenciaAbrangencia AMBITO =
            new ReferenciaAbrangencia(ORGANIZACAO, "ESTABELECIMENTO", ESTABELECIMENTO);

    @Mock ContextoOrganizacao contexto;
    @Mock AutorizacaoAbrangenciaService autorizacao;
    @Mock ProdutoRepository produtos;
    @Mock MovimentoEstoqueRepository movimentos;
    @Mock SelecaoEstoqueService selecao;
    @InjectMocks ConsultaEstoqueService service;

    @BeforeEach
    void configurarContexto() {
        when(contexto.getIdOrganizacao()).thenReturn(ORGANIZACAO);
    }

    @Test
    void retornaSaldoNoEstabelecimentoAutorizado() {
        configurarProduto();
        when(movimentos.consultarSaldoFisico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, Tipo.ENTRADA))
                .thenReturn(Optional.of(new BigDecimal("7.125000")));

        var saldo = service.consultarSaldo(ESTABELECIMENTO, PRODUTO);

        assertThat(saldo.idEstabelecimento()).isEqualTo(ESTABELECIMENTO);
        assertThat(saldo.idProduto()).isEqualTo(PRODUTO);
        assertThat(saldo.idUnidadeMedida()).isEqualTo(UNIDADE);
        assertThat(saldo.saldoFisico()).isEqualByComparingTo("7.125000");

        var ordem = inOrder(autorizacao, produtos, movimentos);
        ordem.verify(autorizacao).exigirPermissao(PERMISSAO, AMBITO);
        ordem.verify(produtos).findByIdAndOrganizacaoIdAndStatus(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO);
        ordem.verify(movimentos).consultarSaldoFisico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, Tipo.ENTRADA);
    }

    @Test
    void retornaZeroSemMovimentos() {
        configurarProduto();
        when(movimentos.consultarSaldoFisico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, Tipo.ENTRADA))
                .thenReturn(Optional.empty());

        assertThat(service.consultarSaldo(ESTABELECIMENTO, PRODUTO).saldoFisico()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void recusaEstabelecimentoSemConsultarProdutoOuMovimentos() {
        var acessoNegado = new AccessDeniedException("Acesso negado.");
        doThrow(acessoNegado).when(autorizacao).exigirPermissao(PERMISSAO, AMBITO);

        assertThatThrownBy(() -> service.consultarSaldo(ESTABELECIMENTO, PRODUTO)).isSameAs(acessoNegado);

        verifyNoInteractions(produtos, movimentos);
    }

    @Test
    void marcaEntradaQuandoOEstornoNaoEstaNaPagina() {
        var paginacao = PageRequest.of(1, 2);
        var produto = mock(ProdutoModel.class);
        var entradaEstornada = mock(MovimentoEstoqueModel.class);
        var outraEntrada = mock(MovimentoEstoqueModel.class);
        when(produtos.findByIdAndOrganizacaoIdAndStatus(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO))
                .thenReturn(Optional.of(produto));
        when(produto.isEstocavel()).thenReturn(true);
        when(entradaEstornada.getTipo()).thenReturn(Tipo.ENTRADA);
        when(outraEntrada.getTipo()).thenReturn(Tipo.ENTRADA);
        when(entradaEstornada.getId()).thenReturn(30L);
        when(outraEntrada.getId()).thenReturn(29L);
        when(movimentos.findByIdOrganizacaoAndIdEstabelecimentoAndIdProdutoOrderByRegistradoEmDescIdDesc(
                ORGANIZACAO, ESTABELECIMENTO, PRODUTO, paginacao))
                .thenReturn(new PageImpl<>(List.of(entradaEstornada, outraEntrada), paginacao, 4));
        when(movimentos.listarEntradasEstornadas(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, Tipo.ESTORNO, List.of(30L, 29L)))
                .thenReturn(List.of(30L));

        var resultado = service.consultarHistorico(ESTABELECIMENTO, PRODUTO, " ", null, null, paginacao);

        assertThat(resultado.getContent()).containsExactly(
                new ConsultaEstoqueService.MovimentoHistorico(entradaEstornada, true),
                new ConsultaEstoqueService.MovimentoHistorico(outraEntrada, false));
        assertThat(resultado.getNumber()).isEqualTo(1);
        assertThat(resultado.getTotalElements()).isEqualTo(4);
        var ordem = inOrder(autorizacao, movimentos);
        ordem.verify(autorizacao).exigirPermissao(PERMISSAO, AMBITO);
        ordem.verify(movimentos).findByIdOrganizacaoAndIdEstabelecimentoAndIdProdutoOrderByRegistradoEmDescIdDesc(
                ORGANIZACAO, ESTABELECIMENTO, PRODUTO, paginacao);
        ordem.verify(movimentos).listarEntradasEstornadas(
                ORGANIZACAO, ESTABELECIMENTO, PRODUTO, Tipo.ESTORNO, List.of(30L, 29L));
    }

    @Test
    void recusaHistoricoSemConsultarProdutoOuMovimentos() {
        var acessoNegado = new AccessDeniedException("Acesso negado.");
        doThrow(acessoNegado).when(autorizacao).exigirPermissao(PERMISSAO, AMBITO);

        assertThatThrownBy(() -> service.consultarHistorico(ESTABELECIMENTO, PRODUTO, "NF 123", null, null, PageRequest.of(0, 2)))
                .isSameAs(acessoNegado);
        verifyNoInteractions(produtos, movimentos);
    }

    @Test
    void pesquisaReferenciaNormalizadaDepoisDeAutorizarEstabelecimento() {
        var paginacao = PageRequest.of(0, 20);
        var produto = mock(ProdutoModel.class);
        when(produtos.findByIdAndOrganizacaoIdAndStatus(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO))
                .thenReturn(Optional.of(produto));
        when(produto.isEstocavel()).thenReturn(true);
        when(movimentos.pesquisarHistorico(
                ORGANIZACAO, ESTABELECIMENTO, PRODUTO, "NF 123", null, null, paginacao))
                .thenReturn(Page.empty(paginacao));

        var resultado = service.consultarHistorico(ESTABELECIMENTO, PRODUTO, "  NF 123  ", null, null, paginacao);

        assertThat(resultado.getContent()).isEmpty();
        var ordem = inOrder(autorizacao, movimentos);
        ordem.verify(autorizacao).exigirPermissao(PERMISSAO, AMBITO);
        ordem.verify(movimentos).pesquisarHistorico(
                ORGANIZACAO, ESTABELECIMENTO, PRODUTO, "NF 123", null, null, paginacao);
        ordem.verifyNoMoreInteractions();
    }

    @Test
    void incluiTodoODiaFinalNaConsultaPorPeriodo() {
        var paginacao = PageRequest.of(0, 20);
        var inicio = LocalDate.of(2026, 12, 1);
        var fim = LocalDate.of(2026, 12, 11);
        var produto = mock(ProdutoModel.class);
        when(produtos.findByIdAndOrganizacaoIdAndStatus(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO))
                .thenReturn(Optional.of(produto));
        when(produto.isEstocavel()).thenReturn(true);
        when(movimentos.pesquisarHistorico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, null,
                inicio.atStartOfDay(), fim.plusDays(1).atStartOfDay(), paginacao))
                .thenReturn(Page.empty(paginacao));

        var resultado = service.consultarHistorico(ESTABELECIMENTO, PRODUTO, null, inicio, fim, paginacao);

        assertThat(resultado.getContent()).isEmpty();
        verify(movimentos).pesquisarHistorico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, null,
                inicio.atStartOfDay(), fim.plusDays(1).atStartOfDay(), paginacao);
    }

    @Test
    void rejeitaPeriodoInvertidoAntesDeConsultarMovimentos() {
        var inicio = LocalDate.of(2026, 12, 11);
        var fim = LocalDate.of(2026, 12, 1);
        var produto = mock(ProdutoModel.class);
        when(produtos.findByIdAndOrganizacaoIdAndStatus(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO))
                .thenReturn(Optional.of(produto));
        when(produto.isEstocavel()).thenReturn(true);

        assertThatThrownBy(() -> service.consultarHistorico(
                ESTABELECIMENTO, PRODUTO, null, inicio, fim, PageRequest.of(0, 20)))
                .isInstanceOf(ValidacaoException.class);
        verifyNoInteractions(movimentos);
    }

    private void configurarProduto() {
        var unidade = mock(UnidadeMedidaModel.class);
        when(unidade.getId()).thenReturn(UNIDADE);
        var produto = mock(ProdutoModel.class);
        when(produto.isEstocavel()).thenReturn(true);
        when(produto.getUnidadeMedida()).thenReturn(unidade);
        when(produtos.findByIdAndOrganizacaoIdAndStatus(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO))
                .thenReturn(Optional.of(produto));
    }
}
