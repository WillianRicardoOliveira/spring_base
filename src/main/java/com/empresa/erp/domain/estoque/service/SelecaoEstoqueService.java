package com.empresa.erp.domain.estoque.service;

import com.empresa.erp.core.contrato.IdentificadorJson;

import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.abrangencia.service.AutorizacaoAbrangenciaService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoRepository;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;

@Service
public class SelecaoEstoqueService {

    private final ContextoOrganizacao contexto;
    private final AutorizacaoAbrangenciaService autorizacao;
    private final EstabelecimentoRepository estabelecimentos;
    private final ProdutoRepository produtos;
    private final TransactionTemplate leitura;

    public SelecaoEstoqueService(ContextoOrganizacao contexto, AutorizacaoAbrangenciaService autorizacao,
            EstabelecimentoRepository estabelecimentos, ProdutoRepository produtos,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager gerenciador) {
        this.contexto = contexto;
        this.autorizacao = autorizacao;
        this.estabelecimentos = estabelecimentos;
        this.produtos = produtos;
        this.leitura = new TransactionTemplate(gerenciador);
        this.leitura.setReadOnly(true);
        this.leitura.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    List<EstabelecimentoSelecionavel> listarEstabelecimentos(String permissao) {
        Long idOrganizacao = contexto.getIdOrganizacao();
        var candidatos = Objects.requireNonNull(leitura.execute(status ->
                estabelecimentos.findAllByEmpresaOrganizacaoIdAndStatus(
                        Pageable.unpaged(Sort.by("nome", "id")), idOrganizacao, StatusEnum.ATIVO)
                        .map(item -> new EstabelecimentoSelecionavel(item.getId(), item.getNome()))
                        .getContent()));

        return candidatos.stream()
                .filter(item -> temAcesso(permissao, idOrganizacao, item.id()))
                .toList();
    }

    Page<ProdutoSelecionavel> pesquisarProdutos(String permissao, long idEstabelecimento, String filtro,
            Pageable paginacao) {
        Long idOrganizacao = contexto.getIdOrganizacao();
        var abrangencia = new ReferenciaAbrangencia(idOrganizacao, "ESTABELECIMENTO", idEstabelecimento);
        return Objects.requireNonNull(leitura.execute(status -> {
            autorizacao.exigirPermissao(permissao, abrangencia);
            String termo = filtro == null ? "" : filtro.strip();
            String nome = "%" + termo.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            return produtos.pesquisarEstocaveis(idOrganizacao, converterCodigo(termo), nome, paginacao)
                    .map(produto -> new ProdutoSelecionavel(
                            produto.getId(), String.valueOf(produto.getCodigo()), produto.getNome(),
                            produto.getUnidadeMedida().getCodigo()));
        }));
    }

    private boolean temAcesso(String permissao, Long idOrganizacao, Long idEstabelecimento) {
        var abrangencia = new ReferenciaAbrangencia(idOrganizacao, "ESTABELECIMENTO", idEstabelecimento);
        try {
            leitura.executeWithoutResult(status -> autorizacao.exigirPermissao(permissao, abrangencia));
            return true;
        } catch (AccessDeniedException | ValidacaoException negado) {
            return false;
        }
    }

    private static Long converterCodigo(String termo) {
        try {
            return Long.valueOf(termo);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    public record EstabelecimentoSelecionavel(@IdentificadorJson Long id, String nome) {}

    public record ProdutoSelecionavel(@IdentificadorJson Long id, String codigo, String nome, String codigoUnidadeMedida) {}
}
