package com.empresa.erp.domain.cadastro.marca.service;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.query.EscapeCharacter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.marca.model.MarcaModel;
import com.empresa.erp.domain.cadastro.marca.record.AtualizaMarcaRecord;
import com.empresa.erp.domain.cadastro.marca.record.DetalheMarcaRecord;
import com.empresa.erp.domain.cadastro.marca.record.ListaMarcaRecord;
import com.empresa.erp.domain.cadastro.marca.record.MarcaRecord;
import com.empresa.erp.domain.cadastro.marca.repository.MarcaRepository;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

import lombok.RequiredArgsConstructor;

/**
 * Executa as operações de Marca na organização atual, preservando unicidade, situações permitidas e auditoria.
 */
@Service
@RequiredArgsConstructor
public class MarcaService {

    private final MarcaRepository repository;
    private final OrganizacaoRepository organizacaoRepository;
    private final ContextoOrganizacao contextoOrganizacao;
    private final UsuarioLogadoService usuarioLogadoService;

    /**
     * Cadastra uma Marca ATIVA na organização atual.
     *
     * @param dados - Dados de cadastro da Marca.
     * @return Dados persistidos, incluindo situação e auditoria.
     * @throws ValidacaoException Se o contexto organizacional for inválido ou o nome já estiver em uso na organização.
     */
    @Transactional(transactionManager = "tenantTransactionManager")
    public DetalheMarcaRecord cadastrar(MarcaRecord dados) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();
        String nome = dados.nome();
        validarNomeDisponivel(idOrganizacao, nome, null);
        MarcaModel marca = new MarcaModel(organizacaoRepository.getReferenceById(idOrganizacao), nome);
        repository.saveAndFlush(marca);
        return new DetalheMarcaRecord(marca);
    }

    /**
     * Lista ou pesquisa as Marcas da organização atual na situação informada.
     *
     * @param paginacao - Parâmetros de paginação e ordenação.
     * @param filtro - Trecho do nome; nulo ou em branco lista sem pesquisa.
     * @param status - Situação obrigatória: ATIVO, INATIVO ou REMOVIDO.
     * @return Página de Marcas correspondentes.
     */
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public Page<ListaMarcaRecord> listar(Pageable paginacao, String filtro, StatusEnum status) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();        
        if (filtro == null || filtro.isBlank()) {
            return repository.findAllByOrganizacaoIdAndStatus(idOrganizacao, status, paginacao).map(ListaMarcaRecord::new);
        }
        String nome = "%" + EscapeCharacter.of('!').escape(filtro.trim()) + "%";
        return repository.pesquisar(idOrganizacao, status, nome, paginacao).map(ListaMarcaRecord::new);
    }

    /**
     * Consulta uma Marca da organização atual, independentemente da situação.
     *
     * @param id - Identificador da Marca.
     * @return Dados da Marca, incluindo situação e auditoria.
     * @throws ValidacaoException Se o contexto organizacional for inválido ou a Marca não for encontrada na organização atual.
     */
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public DetalheMarcaRecord detalhar(Long id) {
        MarcaModel marca = repository.findByIdAndOrganizacaoId(id, contextoOrganizacao.getIdOrganizacao()).orElseThrow(this::naoEncontrada);
        return new DetalheMarcaRecord(marca);
    }

    /**
     * Atualiza os dados da Marca, preservando identificador, organização e situação.
     *
     * @param dados - Dados de atualização da Marca.
     * @return Dados atualizados, incluindo situação e auditoria.
     * @throws ValidacaoException Se o contexto organizacional for inválido, a Marca não for encontrada na organização atual, estiver REMOVIDA ou o nome já estiver em uso.
     */
    @Transactional(transactionManager = "tenantTransactionManager")
    public DetalheMarcaRecord atualizar(AtualizaMarcaRecord dados) {
        MarcaModel marca = buscarParaAtualizacao(dados.id());
        if (marca.getStatus() == StatusEnum.REMOVIDO) {
            throw new ValidacaoException("Marcas removidas nao podem ser alteradas.");
        }
        String nome = dados.nome();
        validarNomeDisponivel(contextoOrganizacao.getIdOrganizacao(), nome, marca.getId());
        marca.atualizar(nome);
        repository.flush();
        return new DetalheMarcaRecord(marca);
    }

    /**
     * Altera uma Marca ATIVA para INATIVA na organização atual.
     *
     * @param id - Identificador da Marca.
     * @return Dados atualizados, incluindo situação e auditoria.
     * @throws ValidacaoException Se o contexto organizacional for inválido, a Marca não for encontrada na organização atual ou não estiver ATIVA.
     */
    @Transactional(transactionManager = "tenantTransactionManager")
    public DetalheMarcaRecord inativar(Long id) {
        MarcaModel marca = buscarParaAtualizacao(id);
        if (marca.getStatus() != StatusEnum.ATIVO) {
            throw new ValidacaoException("Somente marcas ativas podem ser inativadas.");
        }
        marca.inativar();
        repository.flush();
        return new DetalheMarcaRecord(marca);
    }

    /**
     * Altera uma Marca INATIVA para ATIVA na organização atual.
     *
     * @param id - Identificador da Marca.
     * @return Dados atualizados, incluindo situação e auditoria.
     * @throws ValidacaoException Se o contexto organizacional for inválido, a Marca não for encontrada na organização atual ou não estiver INATIVA.
     */
    @Transactional(transactionManager = "tenantTransactionManager")
    public DetalheMarcaRecord reativar(Long id) {
        MarcaModel marca = buscarParaAtualizacao(id);
        if (marca.getStatus() != StatusEnum.INATIVO) {
            throw new ValidacaoException("Somente marcas inativas podem ser reativadas.");
        }
        marca.reativar();
        repository.flush();
        return new DetalheMarcaRecord(marca);
    }

    /**
     * Exclui logicamente uma Marca da organização atual, registrando a auditoria de remoção.
     *
     * <p>O bloqueio de exclusão por vínculos com Produtos depende da implementação dessa integração.</p>
     *
     * @param id - Identificador da Marca.
     * @throws ValidacaoException Se o contexto organizacional ou o usuário autenticado forem inválidos, a Marca não for encontrada na organização atual ou já estiver REMOVIDA.
     */
    @Transactional(transactionManager = "tenantTransactionManager")
    public void excluir(Long id) {
        MarcaModel marca = buscarParaAtualizacao(id);
        if (marca.getStatus() == StatusEnum.REMOVIDO) {
            throw new ValidacaoException("Marca ja removida.");
        }
        marca.remover(usuarioLogadoService.getId());
    }

    /**
     * Disponibiliza as Marcas ATIVAS da organização atual para seleção.
     *
     * @return Lista de Marcas disponíveis ou lista vazia quando não encontradas.
     */
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public List<ListaMarcaRecord> listarOpcoes() {
        return repository.findAllByOrganizacaoIdAndStatus(contextoOrganizacao.getIdOrganizacao(), StatusEnum.ATIVO).stream().map(ListaMarcaRecord::new).toList();
    }

    /**
     * Busca uma Marca da organização atual com bloqueio de escrita até o término da transação.
     *
     * @param id - Identificador da Marca.
     * @return Marca encontrada para atualização.
     * @throws ValidacaoException Se o contexto organizacional for inválido ou a Marca não for encontrada na organização atual.
     */
    private MarcaModel buscarParaAtualizacao(Long id) {
        MarcaModel marca = repository.buscarParaAtualizacao(id, contextoOrganizacao.getIdOrganizacao()).orElseThrow(this::naoEncontrada);
        return marca;
    }

    /**
     * Verifica a disponibilidade do nome entre Marcas ATIVAS ou INATIVAS da organização.
     *
     * @param idOrganizacao - Identificador da organização.
     * @param nome - Nome normalizado pelo Record.
     * @param idIgnorado - Identificador da Marca desconsiderada na atualização, ou nulo no cadastro.
     * @throws ValidacaoException Se outra Marca utilizar um nome equivalente na organização.
     */
    private void validarNomeDisponivel(Long idOrganizacao, String nome, Long idIgnorado) {
        if (repository.contarNomesReservados(idOrganizacao, nome, idIgnorado) > 0) {
            throw new ValidacaoException("Ja existe uma marca com este nome na organizacao.");
        }
    }

    /**
     * Cria a exceção para uma Marca não encontrada na organização atual.
     *
     * @return Exceção com a mensagem de Marca não encontrada.
     */
    private ValidacaoException naoEncontrada() {
        return new ValidacaoException("Marca nao encontrada.");
    }
    
}
