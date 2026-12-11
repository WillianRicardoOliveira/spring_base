package com.empresa.erp.domain.estoque.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.abrangencia.service.AutorizacaoAbrangenciaService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoRepository;
import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel;
import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel.Tipo;
import com.empresa.erp.domain.estoque.repository.MovimentoEstoqueRepository;
import com.empresa.erp.domain.estoque.service.SelecaoEstoqueService.EstabelecimentoSelecionavel;
import com.empresa.erp.domain.estoque.service.SelecaoEstoqueService.ProdutoSelecionavel;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ConsultaEstoqueService {

    private static final String PERMISSAO_CONSULTAR = "ESTOQUE_CONSULTAR";

    private final ContextoOrganizacao contextoOrganizacao;
    private final AutorizacaoAbrangenciaService autorizacao;
    private final ProdutoRepository produtos;
    private final MovimentoEstoqueRepository movimentos;
    private final SelecaoEstoqueService selecao;

    public List<EstabelecimentoSelecionavel> listarEstabelecimentos() {
        return selecao.listarEstabelecimentos(PERMISSAO_CONSULTAR);
    }

    public Page<ProdutoSelecionavel> pesquisarProdutos(long idEstabelecimento, String filtro, Pageable paginacao) {
        return selecao.pesquisarProdutos(PERMISSAO_CONSULTAR, idEstabelecimento, filtro, paginacao);
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public SaldoEstoque consultarSaldo(long idEstabelecimento, long idProduto) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();
        ProdutoModel produto = validarConsulta(idOrganizacao, idEstabelecimento, idProduto);
        BigDecimal saldo = movimentos.consultarSaldoFisico(idOrganizacao, idEstabelecimento, idProduto, Tipo.ENTRADA)
                .orElse(BigDecimal.ZERO);

        var unidade = produto.getUnidadeMedida();
        return new SaldoEstoque(idEstabelecimento, idProduto, unidade.getId(), unidade.getCodigo(), saldo);
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public Page<MovimentoHistorico> consultarHistorico(long idEstabelecimento, long idProduto, String referencia,
            LocalDate dataInicial, LocalDate dataFinal, Pageable paginacao) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();
        validarConsulta(idOrganizacao, idEstabelecimento, idProduto);
        if (dataInicial != null && dataFinal != null && dataInicial.isAfter(dataFinal)) {
            throw new ValidacaoException("A data inicial deve ser anterior ou igual a data final.");
        }

        String termo = referencia == null || referencia.isBlank() ? null : referencia.strip();
        var inicio = dataInicial == null ? null : dataInicial.atStartOfDay();
        var fimExclusivo = dataFinal == null || LocalDate.MAX.equals(dataFinal)
                ? null : dataFinal.plusDays(1).atStartOfDay();
        var historico = termo == null && inicio == null && fimExclusivo == null
                ? movimentos.findByIdOrganizacaoAndIdEstabelecimentoAndIdProdutoOrderByRegistradoEmDescIdDesc(
                        idOrganizacao, idEstabelecimento, idProduto, paginacao)
                : movimentos.pesquisarHistorico(idOrganizacao, idEstabelecimento, idProduto, termo, inicio,
                        fimExclusivo, paginacao);
        var idsEntradas = historico.getContent().stream()
                .filter(movimento -> movimento.getTipo() == Tipo.ENTRADA)
                .map(MovimentoEstoqueModel::getId)
                .toList();
        Set<Long> entradasEstornadas = idsEntradas.isEmpty() ? Set.of() : new HashSet<>(
                movimentos.listarEntradasEstornadas(idOrganizacao, idEstabelecimento, idProduto, Tipo.ESTORNO, idsEntradas));
        return historico.map(movimento -> new MovimentoHistorico(movimento, entradasEstornadas.contains(movimento.getId())));
    }

    private ProdutoModel validarConsulta(Long idOrganizacao, long idEstabelecimento, long idProduto) {
        if (idProduto <= 0) {
            throw new ValidacaoException("Produto invalido.");
        }

        var abrangencia = new ReferenciaAbrangencia(idOrganizacao, "ESTABELECIMENTO", idEstabelecimento);
        autorizacao.exigirPermissao(PERMISSAO_CONSULTAR, abrangencia);

        return produtos.findByIdAndOrganizacaoIdAndStatus(idProduto, idOrganizacao, StatusEnum.ATIVO)
                .filter(ProdutoModel::isEstocavel)
                .orElseThrow(() -> new ValidacaoException("Produto indisponivel para consulta de estoque."));
    }

    public record MovimentoHistorico(MovimentoEstoqueModel movimento, boolean entradaEstornada) {}

    public record SaldoEstoque(long idEstabelecimento, long idProduto, Long idUnidadeMedida,
            String codigoUnidadeMedida, BigDecimal saldoFisico) {}
}
