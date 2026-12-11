package com.empresa.erp.domain.cadastro.produto.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;
import com.empresa.erp.domain.cadastro.produto.record.AtualizaProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.DetalheProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.ListaProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.ProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoRepository;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;
import com.empresa.erp.domain.cadastro.unidademedida.service.UnidadeMedidaService;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

import com.empresa.erp.domain.estoque.repository.MovimentoEstoqueRepository;

import lombok.RequiredArgsConstructor;

/**
 * Executa as operações do cadastro de produtos na organização atual,
 * preservando código interno, auditoria e exclusão lógica.
 */
@Service
@RequiredArgsConstructor
public class ProdutoService {

    private final ProdutoRepository repository;
    private final ProdutoSequenciaService sequenciaService;
    private final OrganizacaoRepository organizacaoRepository;
    private final ContextoOrganizacao contextoOrganizacao;
    private final UsuarioLogadoService usuarioLogadoService;
    private final UnidadeMedidaService unidadeMedidaService;
    private final MovimentoEstoqueRepository movimentosEstoque;

    /**
     * Cadastra um produto com unidade elegível e código gerado na mesma transação.
     *
     * @param dados dados de entrada validados
     * @return produto persistido com a Unidade de Medida carregada
     * @throws ValidacaoException se o contexto ou a Unidade de Medida forem inválidos
     */
    @Transactional(transactionManager = "tenantTransactionManager")
    public ProdutoModel cadastrar(ProdutoRecord dados) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();
        UnidadeMedidaModel unidadeMedida =
                unidadeMedidaService.buscarParaAssociacao(dados.unidadeMedida());
        Long codigo = sequenciaService.gerar(idOrganizacao);
        return repository.save(new ProdutoModel(
                organizacaoRepository.getReferenceById(idOrganizacao),
                codigo, dados.nome(), dados.descricao(), unidadeMedida));
    }

    /**
     * Lista ou pesquisa os produtos ATIVOS da organização atual.
     *
     * @param paginacao parâmetros de paginação e ordenação
     * @param filtro código exato ou trecho do nome; vazio para listar sem pesquisa
     * @return página de produtos correspondentes
     */
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public Page<ListaProdutoRecord> listar(Pageable paginacao, String filtro) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();
        if (filtro == null || filtro.isBlank()) {
            return repository.findAllByOrganizacaoIdAndStatus(
                    idOrganizacao, StatusEnum.ATIVO, paginacao)
                    .map(ListaProdutoRecord::new);
        }
        String termo = filtro.trim();
        String nome = "%" + termo.replace("!", "!!")
                .replace("%", "!%").replace("_", "!_") + "%";
        return repository.pesquisar(
                idOrganizacao, StatusEnum.ATIVO, converterCodigo(termo), nome, paginacao)
                .map(ListaProdutoRecord::new);
    }

    /**
     * Consulta o produto e prepara seus dados dentro do contexto de persistência.
     *
     * @param id identificador do produto
     * @return dados do produto, unidade vinculada e auditoria
     * @throws ValidacaoException se o produto estiver indisponível na organização atual
     */
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public DetalheProdutoRecord detalhar(Long id) {
        return new DetalheProdutoRecord(repository.findByIdAndOrganizacaoIdAndStatus(
                id, contextoOrganizacao.getIdOrganizacao(), StatusEnum.ATIVO)
                .orElseThrow(this::naoEncontrado));
    }

    /**
     * Atualiza os dados do produto, preservando o vínculo com a unidade quando
     * seu identificador não mudar. Uma nova unidade deve estar elegível.
     *
     * @param dados dados de edição validados
     * @return dados atualizados, incluindo auditoria
     * @throws ValidacaoException se o produto estiver indisponível ou a nova
     *         Unidade de Medida não for elegível
     */
    @Transactional(transactionManager = "tenantTransactionManager")
    public DetalheProdutoRecord atualizar(AtualizaProdutoRecord dados) {
        ProdutoModel produto = buscarParaAtualizacao(dados.id());
        UnidadeMedidaModel unidadeMedida = produto.getUnidadeMedida();

        if (!unidadeMedida.getId().equals(dados.unidadeMedida())) {
            if (movimentosEstoque.existsByIdOrganizacaoAndIdProduto(contextoOrganizacao.getIdOrganizacao(), dados.id())) {
                throw new ValidacaoException("A unidade de medida nao pode ser alterada apos movimentacao de estoque.");
            }
            unidadeMedida =
                    unidadeMedidaService.buscarParaAssociacao(dados.unidadeMedida());
        }

        produto.atualizar(dados.nome(), dados.descricao(), unidadeMedida);
        // Sincroniza a auditoria de atualização antes de construir a resposta.
        repository.flush();
        return new DetalheProdutoRecord(produto);
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public void habilitarEstoque(Long id) {
        buscarParaAtualizacao(id).habilitarEstoque();
    }

    /**
     * Exclui logicamente o produto, preservando seu código e registrando o responsável.
     *
     * @param id identificador do produto
     * @throws ValidacaoException se o produto estiver indisponível na organização atual
     */
    @Transactional(transactionManager = "tenantTransactionManager")
    public void excluir(Long id) {
        ProdutoModel produto = buscarParaAtualizacao(id);
        // Novos vínculos impeditivos deverão ser validados sob este mesmo lock,
        // conforme RN-005/ET-PRODUTOS.
        produto.remover(usuarioLogadoService.getId());
    }

    private ProdutoModel buscarParaAtualizacao(Long id) {
        return repository.buscarParaAtualizacao(
                id, contextoOrganizacao.getIdOrganizacao(), StatusEnum.ATIVO)
                .orElseThrow(this::naoEncontrado);
    }

    private ValidacaoException naoEncontrado() {
        return new ValidacaoException("Produto nao encontrado ou removido.");
    }

    private Long converterCodigo(String termo) {
        if (!termo.matches("[0-9]+")) {
            return null;
        }
        try {
            return Long.valueOf(termo);
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
