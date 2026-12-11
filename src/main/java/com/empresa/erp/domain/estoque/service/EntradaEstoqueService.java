package com.empresa.erp.domain.estoque.service;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.abrangencia.service.AutorizacaoAbrangenciaService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoRepository;
import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel;
import com.empresa.erp.domain.estoque.repository.MovimentoEstoqueRepository;

@Service
public class EntradaEstoqueService {

    private static final String PERMISSAO_REGISTRAR = "ESTOQUE_ENTRADA_REGISTRAR";
    private static final String PERMISSAO_ESTORNAR = "ESTOQUE_ENTRADA_ESTORNAR";
    private static final String CHAVE_UNICA = "uk_mov_estoque_chave";

    private final ContextoOrganizacao contextoOrganizacao;
    private final UsuarioLogadoService usuarioLogado;
    private final AutorizacaoAbrangenciaService autorizacao;
    private final ProdutoRepository produtoRepository;
    private final SelecaoEstoqueService selecao;
    private final MovimentoEstoqueRepository movimentos;
    private final TransactionTemplate transacao;

    public EntradaEstoqueService(ContextoOrganizacao contextoOrganizacao, UsuarioLogadoService usuarioLogado,
            AutorizacaoAbrangenciaService autorizacao, ProdutoRepository produtoRepository,
            SelecaoEstoqueService selecao, MovimentoEstoqueRepository movimentos,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager gerenciador) {
        this.contextoOrganizacao = contextoOrganizacao;
        this.usuarioLogado = usuarioLogado;
        this.autorizacao = autorizacao;
        this.produtoRepository = produtoRepository;
        this.selecao = selecao;
        this.movimentos = movimentos;
        this.transacao = new TransactionTemplate(gerenciador);
        this.transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transacao.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public List<EstabelecimentoParaEntrada> listarEstabelecimentos() {
        return selecao.listarEstabelecimentos(PERMISSAO_REGISTRAR).stream()
                .map(item -> new EstabelecimentoParaEntrada(item.id(), item.nome()))
                .toList();
    }

    public record EstabelecimentoParaEntrada(Long id, String nome) {}

    public Page<ProdutoParaEntrada> pesquisarProdutos(long idEstabelecimento, String filtro, Pageable paginacao) {
        return selecao.pesquisarProdutos(PERMISSAO_REGISTRAR, idEstabelecimento, filtro, paginacao)
                .map(item -> new ProdutoParaEntrada(
                        item.id(), item.codigo(), item.nome(), item.codigoUnidadeMedida()));
    }

    public record ProdutoParaEntrada(Long id, String codigo, String nome, String codigoUnidadeMedida) {}

    public MovimentoEstoqueModel registrar(long idEstabelecimento, long idProduto, BigDecimal quantidade,
            UUID chaveIdempotencia, String referenciaOrigem) {
        if (idProduto <= 0) {
            throw new ValidacaoException("Produto invalido.");
        }
        if (chaveIdempotencia == null) {
            throw new ValidacaoException("Chave de idempotencia obrigatoria.");
        }
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();
        var abrangencia = new ReferenciaAbrangencia(idOrganizacao, "ESTABELECIMENTO", idEstabelecimento);
        String referencia = referenciaOrigem == null ? null : referenciaOrigem.strip();
        return gravarComReleitura(() -> {
            autorizacao.exigirPermissao(PERMISSAO_REGISTRAR, abrangencia);
            var anterior = movimentos.findByIdOrganizacaoAndChaveIdempotencia(idOrganizacao, chaveIdempotencia);
            if (anterior.isPresent()) {
                return conferirRepeticao(anterior.get(), idEstabelecimento, idProduto, quantidade, referencia);
            }

            var produto = produtoRepository.buscarParaAtualizacao(idProduto, idOrganizacao, StatusEnum.ATIVO)
                    .filter(ProdutoModel::isEstocavel)
                    .orElseThrow(() -> new ValidacaoException("Produto indisponivel para entrada de estoque."));
            var movimento = MovimentoEstoqueModel.entrada(idOrganizacao, idEstabelecimento, idProduto,
                    produto.getUnidadeMedida().getId(), exigirUsuarioLogado(), quantidade, chaveIdempotencia, referencia);
            return movimentos.saveAndFlush(movimento);
        }, falha -> {
            autorizacao.exigirPermissao(PERMISSAO_REGISTRAR, abrangencia);
            return movimentos.findByIdOrganizacaoAndChaveIdempotencia(idOrganizacao, chaveIdempotencia)
                    .map(anterior -> conferirRepeticao(anterior, idEstabelecimento, idProduto, quantidade, referencia))
                    .orElseThrow(() -> falha);
        });
    }

    public MovimentoEstoqueModel estornar(long idEntrada, UUID chaveIdempotencia, String motivoEstorno) {
        if (idEntrada <= 0) {
            throw new ValidacaoException("Entrada de estoque invalida.");
        }
        if (chaveIdempotencia == null) {
            throw new ValidacaoException("Chave de idempotencia obrigatoria.");
        }

        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();
        String motivo = motivoEstorno == null ? null : motivoEstorno.strip();
        return gravarComReleitura(() -> {
            var entrada = buscarEntradaAutorizada(idOrganizacao, idEntrada);
            produtoRepository.buscarParaAtualizacao(entrada.getIdProduto(), idOrganizacao, StatusEnum.ATIVO)
                    .orElseThrow(() -> new ValidacaoException("Produto indisponivel para estorno de estoque."));

            var anterior = movimentos.findByIdOrganizacaoAndChaveIdempotencia(idOrganizacao, chaveIdempotencia);
            if (anterior.isPresent()) {
                return conferirRepeticaoEstorno(anterior.get(), entrada, motivo);
            }
            if (movimentos.existsByIdOrganizacaoAndIdMovimentoOriginal(idOrganizacao, idEntrada)) {
                throw new DataIntegrityViolationException("Esta entrada ja possui estorno.");
            }

            BigDecimal saldo = movimentos.consultarSaldoFisico(idOrganizacao, entrada.getIdEstabelecimento(),
                    entrada.getIdProduto(), MovimentoEstoqueModel.Tipo.ENTRADA).orElse(BigDecimal.ZERO);
            if (saldo.compareTo(entrada.getQuantidade()) < 0) {
                throw new ValidacaoException("O estorno deixaria o saldo de estoque negativo.");
            }

            return movimentos.saveAndFlush(entrada.estornar(exigirUsuarioLogado(), chaveIdempotencia, motivo));
        }, falha -> {
            var entrada = buscarEntradaAutorizada(idOrganizacao, idEntrada);
            return movimentos.findByIdOrganizacaoAndChaveIdempotencia(idOrganizacao, chaveIdempotencia)
                    .map(anterior -> conferirRepeticaoEstorno(anterior, entrada, motivo))
                    .orElseThrow(() -> falha);
        });
    }

    private MovimentoEstoqueModel buscarEntradaAutorizada(Long idOrganizacao, long idEntrada) {
        var entrada = movimentos.findByIdAndIdOrganizacaoAndTipo(idEntrada, idOrganizacao, MovimentoEstoqueModel.Tipo.ENTRADA)
                .orElseThrow(() -> new AccessDeniedException("Acesso negado."));
        autorizacao.exigirPermissao(PERMISSAO_ESTORNAR,
                new ReferenciaAbrangencia(idOrganizacao, "ESTABELECIMENTO", entrada.getIdEstabelecimento()));
        return entrada;
    }

    private long exigirUsuarioLogado() {
        Long idUsuario = usuarioLogado.getId();
        if (idUsuario == null || idUsuario <= 0) {
            throw new ValidacaoException("Usuario autenticado invalido.");
        }
        return idUsuario;
    }

    private MovimentoEstoqueModel gravarComReleitura(Supplier<MovimentoEstoqueModel> gravar,
            Function<DataIntegrityViolationException, MovimentoEstoqueModel> reler) {
        try {
            return transacao.execute(status -> gravar.get());
        } catch (DataIntegrityViolationException falha) {
            if (!duplicidadeDaChave(falha)) {
                throw falha;
            }
            // A tentativa de escrita já foi revertida antes da releitura.
            return transacao.execute(status -> reler.apply(falha));
        }
    }

    private static MovimentoEstoqueModel conferirRepeticaoEstorno(MovimentoEstoqueModel anterior,
            MovimentoEstoqueModel entrada, String motivo) {
        if (anterior.getTipo() != MovimentoEstoqueModel.Tipo.ESTORNO
                || !entrada.getId().equals(anterior.getIdMovimentoOriginal())
                || motivo == null || !motivo.equals(anterior.getMotivoEstorno())) {
            throw new DataIntegrityViolationException("Chave de idempotencia reutilizada com dados diferentes.");
        }
        return anterior;
    }

    private static MovimentoEstoqueModel conferirRepeticao(MovimentoEstoqueModel anterior, long idEstabelecimento,
            long idProduto, BigDecimal quantidade, String referencia) {
        if (anterior.getTipo() != MovimentoEstoqueModel.Tipo.ENTRADA
                || anterior.getIdEstabelecimento() != idEstabelecimento
                || anterior.getIdProduto() != idProduto
                || quantidade == null || quantidade.scale() > 6
                || anterior.getQuantidade().compareTo(quantidade) != 0
                || referencia == null || !referencia.equals(anterior.getReferenciaOrigem())) {
            throw new DataIntegrityViolationException("Chave de idempotencia reutilizada com dados diferentes.");
        }
        return anterior;
    }

    private static boolean duplicidadeDaChave(Throwable falha) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof ConstraintViolationException violacao
                    && violacao.getErrorCode() == 1062 && chaveDoMovimento(violacao.getConstraintName())) {
                return true;
            }
            if (causa instanceof SQLException sql && sql.getErrorCode() == 1062 && sql.getMessage() != null) {
                String mensagem = sql.getMessage();
                int inicio = mensagem.lastIndexOf(" for key '");
                if (inicio >= 0 && mensagem.endsWith("'")
                        && chaveDoMovimento(mensagem.substring(inicio + 10, mensagem.length() - 1))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean chaveDoMovimento(String chave) {
        return CHAVE_UNICA.equals(chave) || ("movimento_estoque." + CHAVE_UNICA).equals(chave);
    }
}
