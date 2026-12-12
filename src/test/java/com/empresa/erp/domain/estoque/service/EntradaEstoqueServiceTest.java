package com.empresa.erp.domain.estoque.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.abrangencia.service.AutorizacaoAbrangenciaService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoRepository;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;
import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel;
import com.empresa.erp.domain.estoque.repository.MovimentoEstoqueRepository;

class EntradaEstoqueServiceTest {

    private static final long ORGANIZACAO = 11L;
    private static final long ESTABELECIMENTO = 12L;
    private static final long PRODUTO = 13L;
    private static final long UNIDADE = 14L;
    private static final long OPERADOR = 15L;
    private static final UUID CHAVE = UUID.fromString("81566c33-e0da-4bfe-a6c3-844d3dd6cf4d");
    private static final long ENTRADA = 16L;
    private static final UUID CHAVE_ESTORNO = UUID.fromString("924c85bb-62d8-41d8-839d-7bc18f498057");
    private static final String PERMISSAO_ESTORNAR = "ESTOQUE_ENTRADA_ESTORNAR";
    private static final String MOTIVO = "Recebimento cancelado";
    private static final String REFERENCIA = "Recebimento 27";
    private static final String PERMISSAO = "ESTOQUE_ENTRADA_REGISTRAR";
    private static final String PERMISSAO_SAIDA = "ESTOQUE_SAIDA_REGISTRAR";
    private static final BigDecimal QUANTIDADE = new BigDecimal("10.000");
    private static final ReferenciaAbrangencia AMBITO =
            new ReferenciaAbrangencia(ORGANIZACAO, "ESTABELECIMENTO", ESTABELECIMENTO);

    private final ContextoOrganizacao contexto = mock(ContextoOrganizacao.class);
    private final UsuarioLogadoService usuario = mock(UsuarioLogadoService.class);
    private final AutorizacaoAbrangenciaService autorizacao = mock(AutorizacaoAbrangenciaService.class);
    private final ProdutoRepository produtos = mock(ProdutoRepository.class);
    private final EstabelecimentoRepository estabelecimentos = mock(EstabelecimentoRepository.class);
    private final MovimentoEstoqueRepository movimentos = mock(MovimentoEstoqueRepository.class);
    private final PlatformTransactionManager transacoes = mock(PlatformTransactionManager.class);
    private final EntradaEstoqueService service =
            new EntradaEstoqueService(contexto, usuario, autorizacao, produtos,
                    new SelecaoEstoqueService(contexto, autorizacao, estabelecimentos, produtos, transacoes),
                    movimentos, transacoes);

    @BeforeEach
    void configurarContexto() {
        when(contexto.getIdOrganizacao()).thenReturn(ORGANIZACAO);
        when(transacoes.getTransaction(any())).thenAnswer(invocacao -> new SimpleTransactionStatus(true));
    }

    @Test
    void listaSomenteEstabelecimentosAutorizadosDaOrganizacao() {
        long outroId = 21L;
        var autorizado = mock(EstabelecimentoModel.class);
        var negado = mock(EstabelecimentoModel.class);
        when(autorizado.getId()).thenReturn(ESTABELECIMENTO);
        when(autorizado.getNome()).thenReturn("Matriz");
        when(negado.getId()).thenReturn(outroId);
        when(estabelecimentos.findAllByEmpresaOrganizacaoIdAndStatus(
                Pageable.unpaged(Sort.by("nome", "id")), ORGANIZACAO, StatusEnum.ATIVO))
                .thenReturn(new PageImpl<>(List.of(autorizado, negado)));
        var outroAmbito = new ReferenciaAbrangencia(ORGANIZACAO, "ESTABELECIMENTO", outroId);
        doThrow(new AccessDeniedException("Acesso negado."))
                .when(autorizacao).exigirPermissao(PERMISSAO, outroAmbito);

        assertThat(service.listarEstabelecimentos())
                .containsExactly(new EntradaEstoqueService.EstabelecimentoParaEntrada(ESTABELECIMENTO, "Matriz"));

        verify(autorizacao).exigirPermissao(PERMISSAO, AMBITO);
        verify(autorizacao).exigirPermissao(PERMISSAO, outroAmbito);
    }

    @Test
    void gravaEntradaAutorizadaComProdutoBloqueado() {
        configurarProdutoEstocavel();
        when(movimentos.saveAndFlush(any(MovimentoEstoqueModel.class)))
                .thenAnswer(invocacao -> invocacao.getArgument(0));

        MovimentoEstoqueModel movimento = registrar();

        assertThat(movimento.getIdOrganizacao()).isEqualTo(ORGANIZACAO);
        assertThat(movimento.getIdEstabelecimento()).isEqualTo(ESTABELECIMENTO);
        assertThat(movimento.getIdProduto()).isEqualTo(PRODUTO);
        assertThat(movimento.getIdUnidadeMedida()).isEqualTo(UNIDADE);
        assertThat(movimento.getIdUsuario()).isEqualTo(OPERADOR);
        assertThat(movimento.getTipo()).isEqualTo(MovimentoEstoqueModel.Tipo.ENTRADA);
        assertThat(movimento.getQuantidade()).isEqualByComparingTo(QUANTIDADE);
        assertThat(movimento.getReferenciaOrigem()).isEqualTo(REFERENCIA);

        var ordem = inOrder(autorizacao, produtos, movimentos, transacoes);
        ordem.verify(autorizacao).exigirPermissao(PERMISSAO, AMBITO);
        ordem.verify(produtos).buscarParaAtualizacao(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO);
        ordem.verify(movimentos).saveAndFlush(movimento);
        ordem.verify(transacoes).commit(any());
    }

    @Test
    void devolveMovimentoOriginalSemGravarNovamente() {
        MovimentoEstoqueModel anterior = entradaPersistida();
        when(movimentos.findByIdOrganizacaoAndChaveIdempotencia(ORGANIZACAO, CHAVE))
                .thenReturn(Optional.of(anterior));

        assertThat(registrar()).isSameAs(anterior);

        verify(autorizacao).exigirPermissao(PERMISSAO, AMBITO);
        verifyNoInteractions(produtos);
        verify(movimentos, never()).saveAndFlush(any());
    }

    @Test
    void rejeitaReutilizacaoDaChaveComQuantidadeDivergente() {
        when(movimentos.findByIdOrganizacaoAndChaveIdempotencia(ORGANIZACAO, CHAVE))
                .thenReturn(Optional.of(entradaPersistida()));

        assertThatThrownBy(() -> service.registrar(ESTABELECIMENTO, PRODUTO, BigDecimal.ONE, CHAVE, REFERENCIA))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("dados diferentes");

        verifyNoInteractions(produtos);
        verify(movimentos, never()).saveAndFlush(any());
        verify(transacoes).rollback(any());
    }

    @Test
    void reconciliaDuplicidadeSomenteAposReverterATentativaDeGravacao() {
        configurarProdutoEstocavel();
        MovimentoEstoqueModel anterior = entradaPersistida();
        when(movimentos.findByIdOrganizacaoAndChaveIdempotencia(ORGANIZACAO, CHAVE))
                .thenReturn(Optional.empty(), Optional.of(anterior));
        when(movimentos.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("Chave duplicada",
                new SQLException("Duplicate entry for key 'movimento_estoque.uk_mov_estoque_chave'", "23000", 1062)));

        assertThat(registrar()).isSameAs(anterior);

        var ordem = inOrder(transacoes, movimentos, autorizacao);
        ordem.verify(transacoes).getTransaction(any());
        ordem.verify(autorizacao).exigirPermissao(PERMISSAO, AMBITO);
        ordem.verify(movimentos).findByIdOrganizacaoAndChaveIdempotencia(ORGANIZACAO, CHAVE);
        ordem.verify(movimentos).saveAndFlush(any());
        ordem.verify(transacoes).rollback(any());
        ordem.verify(transacoes).getTransaction(any());
        ordem.verify(autorizacao).exigirPermissao(PERMISSAO, AMBITO);
        ordem.verify(movimentos).findByIdOrganizacaoAndChaveIdempotencia(ORGANIZACAO, CHAVE);
        ordem.verify(transacoes).commit(any());
    }

    @Test
    void propagaViolacaoDeIntegridadeDeOutraRestricao() {
        configurarProdutoEstocavel();
        var falha = new DataIntegrityViolationException("Outra restricao",
                new SQLException("Duplicate entry for key 'outra_chave'", "23000", 1062));
        when(movimentos.saveAndFlush(any())).thenThrow(falha);

        assertThatThrownBy(this::registrar).isSameAs(falha);

        verify(transacoes).rollback(any());
        verify(transacoes).getTransaction(any());
        verify(movimentos).findByIdOrganizacaoAndChaveIdempotencia(ORGANIZACAO, CHAVE);
    }

    @Test
    void gravaEstornoIntegralSobBloqueioDoProduto() {
        configurarEntradaOriginal();
        configurarProdutoAtivoParaEstorno();
        when(usuario.getId()).thenReturn(OPERADOR);
        when(movimentos.consultarSaldoFisico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, MovimentoEstoqueModel.Tipo.ENTRADA))
                .thenReturn(Optional.of(BigDecimal.TEN));
        when(movimentos.saveAndFlush(any(MovimentoEstoqueModel.class)))
                .thenAnswer(invocacao -> invocacao.getArgument(0));

        var estorno = service.estornar(ENTRADA, CHAVE_ESTORNO, " " + MOTIVO + " ");

        assertThat(estorno.getTipo()).isEqualTo(MovimentoEstoqueModel.Tipo.ESTORNO);
        assertThat(estorno.getIdMovimentoOriginal()).isEqualTo(ENTRADA);
        assertThat(estorno.getIdUnidadeMedida()).isEqualTo(UNIDADE);
        assertThat(estorno.getQuantidade()).isEqualByComparingTo(QUANTIDADE);
        assertThat(estorno.getMotivoEstorno()).isEqualTo(MOTIVO);

        var ordem = inOrder(autorizacao, produtos, movimentos);
        ordem.verify(autorizacao).exigirPermissao(PERMISSAO_ESTORNAR, AMBITO);
        ordem.verify(produtos).buscarParaAtualizacao(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO);
        ordem.verify(movimentos).consultarSaldoFisico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO,
                MovimentoEstoqueModel.Tipo.ENTRADA);
        ordem.verify(movimentos).saveAndFlush(estorno);
    }

    @Test
    void devolveEstornoOriginalEmRepeticaoIdentica() {
        var entrada = configurarEntradaOriginal();
        configurarProdutoAtivoParaEstorno();
        var estorno = entrada.estornar(OPERADOR, CHAVE_ESTORNO, MOTIVO);
        when(movimentos.findByIdOrganizacaoAndChaveIdempotencia(ORGANIZACAO, CHAVE_ESTORNO))
                .thenReturn(Optional.of(estorno));

        assertThat(service.estornar(ENTRADA, CHAVE_ESTORNO, MOTIVO)).isSameAs(estorno);

        verify(autorizacao).exigirPermissao(PERMISSAO_ESTORNAR, AMBITO);
        verify(movimentos, never()).saveAndFlush(any());
        verify(movimentos, never()).consultarSaldoFisico(any(), any(), any(), any());
    }

    @Test
    void recusaSegundoEstornoComOutraChave() {
        configurarEntradaOriginal();
        configurarProdutoAtivoParaEstorno();
        when(movimentos.existsByIdOrganizacaoAndIdMovimentoOriginal(ORGANIZACAO, ENTRADA)).thenReturn(true);

        assertThatThrownBy(() -> service.estornar(ENTRADA, CHAVE_ESTORNO, MOTIVO))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ja possui estorno");

        verify(movimentos, never()).saveAndFlush(any());
        verify(transacoes).rollback(any());
    }

    @Test
    void recusaEstornoQueDeixariaSaldoNegativo() {
        configurarEntradaOriginal();
        configurarProdutoAtivoParaEstorno();
        when(movimentos.consultarSaldoFisico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, MovimentoEstoqueModel.Tipo.ENTRADA))
                .thenReturn(Optional.of(BigDecimal.ONE));

        assertThatThrownBy(() -> service.estornar(ENTRADA, CHAVE_ESTORNO, MOTIVO))
                .isInstanceOf(ValidacaoException.class)
                .hasMessageContaining("saldo de estoque negativo");

        verify(movimentos, never()).saveAndFlush(any());
        verify(transacoes).rollback(any());
    }

    @Test
    void recusaEstornoSemPermissaoNoEstabelecimento() {
        configurarEntradaOriginal();
        doThrow(new AccessDeniedException("Acesso negado."))
                .when(autorizacao).exigirPermissao(PERMISSAO_ESTORNAR, AMBITO);

        assertThatThrownBy(() -> service.estornar(ENTRADA, CHAVE_ESTORNO, MOTIVO))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(produtos);
        verify(movimentos, never()).saveAndFlush(any());
        verify(movimentos, never()).consultarSaldoFisico(any(), any(), any(), any());
    }

    private MovimentoEstoqueModel configurarEntradaOriginal() {
        var entrada = entradaPersistida();
        ReflectionTestUtils.setField(entrada, "id", ENTRADA);
        when(movimentos.findByIdAndIdOrganizacaoAndTipo(ENTRADA, ORGANIZACAO, MovimentoEstoqueModel.Tipo.ENTRADA))
                .thenReturn(Optional.of(entrada));
        return entrada;
    }

    private void configurarProdutoAtivoParaEstorno() {
        when(produtos.buscarParaAtualizacao(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO))
                .thenReturn(Optional.of(mock(ProdutoModel.class)));
    }

    @Test
    void gravaSaidaAutorizadaAposBloquearProdutoEConferirSaldo() {
        configurarProdutoEstocavel();
        when(movimentos.consultarSaldoFisico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, MovimentoEstoqueModel.Tipo.ENTRADA))
                .thenReturn(Optional.of(QUANTIDADE));
        when(movimentos.saveAndFlush(any(MovimentoEstoqueModel.class)))
                .thenAnswer(invocacao -> invocacao.getArgument(0));

        var movimento = service.registrarSaida(ESTABELECIMENTO, PRODUTO, QUANTIDADE, CHAVE, REFERENCIA);

        assertThat(movimento.getTipo()).isEqualTo(MovimentoEstoqueModel.Tipo.SAIDA);
        assertThat(movimento.getQuantidade()).isEqualByComparingTo(QUANTIDADE);
        var ordem = inOrder(autorizacao, produtos, movimentos);
        ordem.verify(autorizacao).exigirPermissao(PERMISSAO_SAIDA, AMBITO);
        ordem.verify(produtos).buscarParaAtualizacao(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO);
        ordem.verify(movimentos).consultarSaldoFisico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO,
                MovimentoEstoqueModel.Tipo.ENTRADA);
        ordem.verify(movimentos).saveAndFlush(movimento);
    }

    @Test
    void rejeitaSaidaComSaldoInsuficienteSemGravar() {
        configurarProdutoEstocavel();
        when(movimentos.consultarSaldoFisico(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, MovimentoEstoqueModel.Tipo.ENTRADA))
                .thenReturn(Optional.of(BigDecimal.ONE));

        assertThatThrownBy(() -> service.registrarSaida(ESTABELECIMENTO, PRODUTO, QUANTIDADE, CHAVE, REFERENCIA))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Saldo insuficiente para saida de estoque.");
        verify(movimentos, never()).saveAndFlush(any());
    }

    @Test
    void devolveSaidaConfirmadaDuranteAEsperaPeloBloqueioSemReavaliarSaldo() {
        configurarProdutoEstocavel();
        var confirmada = MovimentoEstoqueModel.saida(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, UNIDADE,
                OPERADOR, QUANTIDADE, CHAVE, REFERENCIA);
        when(movimentos.findByIdOrganizacaoAndChaveIdempotencia(ORGANIZACAO, CHAVE))
                .thenReturn(Optional.empty(), Optional.of(confirmada));

        assertThat(service.registrarSaida(ESTABELECIMENTO, PRODUTO, QUANTIDADE, CHAVE, REFERENCIA))
                .isSameAs(confirmada);

        var ordem = inOrder(movimentos, produtos);
        ordem.verify(movimentos).findByIdOrganizacaoAndChaveIdempotencia(ORGANIZACAO, CHAVE);
        ordem.verify(produtos).buscarParaAtualizacao(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO);
        ordem.verify(movimentos).findByIdOrganizacaoAndChaveIdempotencia(ORGANIZACAO, CHAVE);
        verify(movimentos, never()).consultarSaldoFisico(any(), any(), any(), any());
        verify(movimentos, never()).saveAndFlush(any());
    }

    private MovimentoEstoqueModel registrar() {
        return service.registrar(ESTABELECIMENTO, PRODUTO, QUANTIDADE, CHAVE, " " + REFERENCIA + " ");
    }

    private MovimentoEstoqueModel entradaPersistida() {
        return MovimentoEstoqueModel.entrada(ORGANIZACAO, ESTABELECIMENTO, PRODUTO, UNIDADE,
                OPERADOR, BigDecimal.TEN, CHAVE, REFERENCIA);
    }

    private void configurarProdutoEstocavel() {
        var unidade = mock(UnidadeMedidaModel.class);
        when(unidade.getId()).thenReturn(UNIDADE);
        var produto = mock(ProdutoModel.class);
        when(produto.isEstocavel()).thenReturn(true);
        when(produto.getUnidadeMedida()).thenReturn(unidade);
        when(produtos.buscarParaAtualizacao(PRODUTO, ORGANIZACAO, StatusEnum.ATIVO))
                .thenReturn(Optional.of(produto));
        when(usuario.getId()).thenReturn(OPERADOR);
    }
}
