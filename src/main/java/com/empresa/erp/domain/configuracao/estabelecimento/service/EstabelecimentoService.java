package com.empresa.erp.domain.configuracao.estabelecimento.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.usuarioEstabelecimento.repository.UsuarioEstabelecimentoRepository;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.empresa.repository.EmpresaRepository;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.estabelecimento.record.AtualizaEstabelecimentoRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.record.DetalheEstabelecimentoRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.record.EstabelecimentoRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.record.ListaEstabelecimentoRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;
import com.empresa.erp.domain.configuracao.pais.repository.PaisRepository;
import com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.repository.PaisTipoDocumentoFiscalRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class EstabelecimentoService {

    private final EstabelecimentoRepository repository;
    private final EmpresaRepository empresaRepository;
    private final UsuarioEstabelecimentoRepository usuarioEstabelecimentoRepository;
    private final PaisRepository paisRepository;
    private final PaisTipoDocumentoFiscalRepository
            paisTipoDocumentoFiscalRepository;
    private final UsuarioLogadoService usuarioLogadoService;
    private final ContextoOrganizacao contextoOrganizacao;

    @Transactional(transactionManager = "tenantTransactionManager")
    public EstabelecimentoModel cadastrar(EstabelecimentoRecord dados) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();

        EmpresaModel empresa = buscarEmpresaAtiva(
                dados.idEmpresa(),
                idOrganizacao
        );

        String nome = normalizarTexto(dados.nome());
        String pais = normalizarPais(dados.pais());
        String documentoFiscal =
                normalizarDocumentoFiscalOpcional(dados.documentoFiscal());

        validarNomeDisponivel(
                empresa,
                nome
        );

        validarPaisAtivo(pais);

        validarDocumentoFiscalInformado(
                dados.tipoDocumentoFiscal(),
                documentoFiscal
        );

        if (documentoFiscal != null) {
            validarTipoDocumentoFiscalCompativel(
                    pais,
                    dados.tipoDocumentoFiscal()
            );

            validarDocumentoFiscalDisponivel(
                    empresa,
                    pais,
                    dados.tipoDocumentoFiscal(),
                    documentoFiscal
            );
        }

        EstabelecimentoModel estabelecimento =
                new EstabelecimentoModel(empresa, dados);

        return repository.save(estabelecimento);
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public Page<ListaEstabelecimentoRecord> listar(
            Pageable paginacao,
            Long idEmpresa,
            String filtro
    ) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();

        boolean possuiEmpresa = idEmpresa != null;
        boolean possuiFiltro = filtro != null && !filtro.isBlank();

        if (possuiEmpresa && possuiFiltro) {
            return repository
                    .findByEmpresaIdAndEmpresaOrganizacaoIdAndNomeContainingIgnoreCaseAndStatus(
                            paginacao,
                            idEmpresa,
                            idOrganizacao,
                            filtro.trim(),
                            StatusEnum.ATIVO
                    )
                    .map(ListaEstabelecimentoRecord::new);
        }

        if (possuiEmpresa) {
            return repository
                    .findAllByEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                            paginacao,
                            idEmpresa,
                            idOrganizacao,
                            StatusEnum.ATIVO
                    )
                    .map(ListaEstabelecimentoRecord::new);
        }

        if (possuiFiltro) {
            return repository
                    .findByEmpresaOrganizacaoIdAndNomeContainingIgnoreCaseAndStatus(
                            paginacao,
                            idOrganizacao,
                            filtro.trim(),
                            StatusEnum.ATIVO
                    )
                    .map(ListaEstabelecimentoRecord::new);
        }

        return repository
                .findAllByEmpresaOrganizacaoIdAndStatus(
                        paginacao,
                        idOrganizacao,
                        StatusEnum.ATIVO
                )
                .map(ListaEstabelecimentoRecord::new);
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public DetalheEstabelecimentoRecord detalhar(Long id) {
        return new DetalheEstabelecimentoRecord(
                buscarEstabelecimentoAtivo(id)
        );
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public DetalheEstabelecimentoRecord atualizar(
            AtualizaEstabelecimentoRecord dados
    ) {
        EstabelecimentoModel estabelecimento =
                buscarEstabelecimentoAtivo(dados.id());

        String nome = normalizarTexto(dados.nome());
        String pais = normalizarPais(dados.pais());
        String documentoFiscal =
                normalizarDocumentoFiscalOpcional(dados.documentoFiscal());

        validarNomeDisponivelParaAtualizacao(
                estabelecimento.getEmpresa(),
                nome,
                estabelecimento.getId()
        );

        validarPaisAtivo(pais);

        validarDocumentoFiscalInformado(
                dados.tipoDocumentoFiscal(),
                documentoFiscal
        );

        if (documentoFiscal != null) {
            validarTipoDocumentoFiscalCompativel(
                    pais,
                    dados.tipoDocumentoFiscal()
            );

            validarDocumentoFiscalDisponivelParaAtualizacao(
                    estabelecimento.getEmpresa(),
                    pais,
                    dados.tipoDocumentoFiscal(),
                    documentoFiscal,
                    estabelecimento.getId()
            );
        }

        estabelecimento.atualizar(dados);

        return new DetalheEstabelecimentoRecord(estabelecimento);
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public void excluir(Long id) {
        EstabelecimentoModel estabelecimento =
                buscarEstabelecimentoAtivo(id);

        if (usuarioEstabelecimentoRepository.existsByEstabelecimentoIdAndStatus(
                estabelecimento.getId(),
                StatusEnum.ATIVO
        )) {
            throw new ValidacaoException(
                    "Estabelecimento possui usuarios vinculados e nao pode ser removido."
            );
        }

        estabelecimento.remover(usuarioLogadoService.getId());
    }

    private void validarNomeDisponivel(
            EmpresaModel empresa,
            String nome
    ) {
        if (repository.existsByEmpresaAndNomeIgnoreCaseAndStatus(
                empresa,
                nome,
                StatusEnum.ATIVO
        )) {
            throw new ValidacaoException(
                    "Estabelecimento ja cadastrado para esta empresa."
            );
        }
    }

    private void validarNomeDisponivelParaAtualizacao(
            EmpresaModel empresa,
            String nome,
            Long idEstabelecimento
    ) {
        if (repository.existsByEmpresaAndNomeIgnoreCaseAndStatusAndIdNot(
                empresa,
                nome,
                StatusEnum.ATIVO,
                idEstabelecimento
        )) {
            throw new ValidacaoException(
                    "Estabelecimento ja cadastrado para esta empresa."
            );
        }
    }

    private void validarPaisAtivo(String pais) {
        if (!paisRepository.existsByCodigoAndStatus(
                pais,
                StatusEnum.ATIVO
        )) {
            throw new ValidacaoException(
                    "Pais nao encontrado ou inativo."
            );
        }
    }

    private void validarDocumentoFiscalInformado(
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal
    ) {
        boolean possuiTipoDocumentoFiscal = tipoDocumentoFiscal != null;
        boolean possuiDocumentoFiscal = documentoFiscal != null;

        if (possuiTipoDocumentoFiscal != possuiDocumentoFiscal) {
            throw new ValidacaoException(
                    "Tipo de documento fiscal e documento fiscal devem ser informados juntos."
            );
        }
    }

    private void validarTipoDocumentoFiscalCompativel(
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal
    ) {
        if (!paisTipoDocumentoFiscalRepository
                .existsAtivoPorPaisETipoDocumentoFiscal(
                        pais,
                        tipoDocumentoFiscal.name(),
                        StatusEnum.ATIVO
                )) {
            throw new ValidacaoException(
                    "Tipo de documento fiscal nao compativel com o pais informado."
            );
        }
    }

    private void validarDocumentoFiscalDisponivel(
            EmpresaModel empresa,
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal
    ) {
        if (repository
                .existsByEmpresaAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatus(
                        empresa,
                        pais,
                        tipoDocumentoFiscal,
                        documentoFiscal,
                        StatusEnum.ATIVO
                )) {
            throw new ValidacaoException(
                    "Documento fiscal ja cadastrado para esta empresa."
            );
        }
    }

    private void validarDocumentoFiscalDisponivelParaAtualizacao(
            EmpresaModel empresa,
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal,
            Long idEstabelecimento
    ) {
        if (repository
                .existsByEmpresaAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatusAndIdNot(
                        empresa,
                        pais,
                        tipoDocumentoFiscal,
                        documentoFiscal,
                        StatusEnum.ATIVO,
                        idEstabelecimento
                )) {
            throw new ValidacaoException(
                    "Documento fiscal ja cadastrado para esta empresa."
            );
        }
    }

    private EmpresaModel buscarEmpresaAtiva(
            Long idEmpresa,
            Long idOrganizacao
    ) {
        return empresaRepository
                .findByIdAndOrganizacaoIdAndStatus(
                        idEmpresa,
                        idOrganizacao,
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Empresa nao encontrada ou removida."
                        )
                );
    }

    private EstabelecimentoModel buscarEstabelecimentoAtivo(Long id) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();

        return repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        id,
                        idOrganizacao,
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Estabelecimento nao encontrado ou removido."
                        )
                );
    }

    private String normalizarTexto(String texto) {
        return texto == null
                ? null
                : texto.trim().replaceAll("\\s+", " ");
    }

    private String normalizarPais(String pais) {
        String paisNormalizado = normalizarTexto(pais);

        return paisNormalizado == null
                ? null
                : paisNormalizado.toUpperCase();
    }

    private String normalizarDocumentoFiscalOpcional(
            String documentoFiscal
    ) {
        String documentoFiscalNormalizado =
                documentoFiscal == null
                        ? null
                        : documentoFiscal.replaceAll("\\D", "");

        return documentoFiscalNormalizado == null ||
                documentoFiscalNormalizado.isBlank()
                ? null
                : documentoFiscalNormalizado;
    }
}