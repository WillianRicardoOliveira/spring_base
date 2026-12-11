package com.empresa.erp.domain.configuracao.empresa.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.usuarioEmpresa.repository.UsuarioEmpresaRepository;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.empresa.record.AtualizaEmpresaRecord;
import com.empresa.erp.domain.configuracao.empresa.record.DetalheEmpresaRecord;
import com.empresa.erp.domain.configuracao.empresa.record.EmpresaRecord;
import com.empresa.erp.domain.configuracao.empresa.record.ListaEmpresaRecord;
import com.empresa.erp.domain.configuracao.empresa.repository.EmpresaRepository;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;
import com.empresa.erp.domain.configuracao.pais.repository.PaisRepository;
import com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.repository.PaisTipoDocumentoFiscalRepository;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class EmpresaService {

    private final EmpresaRepository repository;
    private final OrganizacaoRepository organizacaoRepository;
    private final EstabelecimentoRepository estabelecimentoRepository;
    private final UsuarioEmpresaRepository usuarioEmpresaRepository;
    private final PaisRepository paisRepository;
    private final PaisTipoDocumentoFiscalRepository
            paisTipoDocumentoFiscalRepository;
    private final UsuarioLogadoService usuarioLogadoService;
    private final ContextoOrganizacao contextoOrganizacao;

    @Transactional(transactionManager = "tenantTransactionManager")
    public EmpresaModel cadastrar(EmpresaRecord dados) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();

        String nome = normalizarTexto(dados.nome());
        String pais = normalizarPais(dados.pais());
        String documentoFiscal =
                normalizarDocumentoFiscal(dados.documentoFiscal());

        validarNomeDisponivel(
                idOrganizacao,
                nome
        );

        validarPaisAtivo(pais);

        validarTipoDocumentoFiscalCompativel(
                pais,
                dados.tipoDocumentoFiscal()
        );

        validarDocumentoFiscalDisponivel(
                idOrganizacao,
                pais,
                dados.tipoDocumentoFiscal(),
                documentoFiscal
        );

        OrganizacaoModel organizacao =
                organizacaoRepository.getReferenceById(idOrganizacao);

        EmpresaModel empresaControladora =
                buscarEmpresaControladora(
                        dados.idEmpresaControladora(),
                        idOrganizacao
                );

        EmpresaModel empresa = new EmpresaModel(
                organizacao,
                empresaControladora,
                dados
        );

        return repository.save(empresa);
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public Page<ListaEmpresaRecord> listar(
            Pageable paginacao,
            String filtro
    ) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();

        if (filtro != null && !filtro.isBlank()) {
            return repository
                    .findByOrganizacaoIdAndNomeContainingIgnoreCaseAndStatus(
                            paginacao,
                            idOrganizacao,
                            filtro.trim(),
                            StatusEnum.ATIVO
                    )
                    .map(ListaEmpresaRecord::new);
        }

        return repository
                .findAllByOrganizacaoIdAndStatus(
                        paginacao,
                        idOrganizacao,
                        StatusEnum.ATIVO
                )
                .map(ListaEmpresaRecord::new);
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public DetalheEmpresaRecord detalhar(Long id) {
        return new DetalheEmpresaRecord(buscarEmpresaAtiva(id));
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public DetalheEmpresaRecord atualizar(AtualizaEmpresaRecord dados) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();

        EmpresaModel empresa = buscarEmpresaAtiva(dados.id());

        String nome = normalizarTexto(dados.nome());
        String pais = normalizarPais(dados.pais());
        String documentoFiscal =
                normalizarDocumentoFiscal(dados.documentoFiscal());

        validarNomeDisponivelParaAtualizacao(
                idOrganizacao,
                nome,
                empresa.getId()
        );

        validarPaisAtivo(pais);

        validarTipoDocumentoFiscalCompativel(
                pais,
                dados.tipoDocumentoFiscal()
        );

        validarDocumentoFiscalDisponivelParaAtualizacao(
                idOrganizacao,
                pais,
                dados.tipoDocumentoFiscal(),
                documentoFiscal,
                empresa.getId()
        );

        EmpresaModel empresaControladora =
                buscarEmpresaControladoraParaAtualizacao(
                        dados.idEmpresaControladora(),
                        idOrganizacao,
                        empresa.getId()
                );

        empresa.atualizar(
                empresaControladora,
                dados
        );

        return new DetalheEmpresaRecord(empresa);
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    public void excluir(Long id) {
        EmpresaModel empresa = buscarEmpresaAtiva(id);

        validarAusenciaDeEmpresasControladas(empresa);
        validarAusenciaDeEstabelecimentos(empresa);
        validarAusenciaDeUsuarios(empresa);

        empresa.remover(usuarioLogadoService.getId());
    }

    private void validarNomeDisponivel(
            Long idOrganizacao,
            String nome
    ) {
        if (repository.existsByOrganizacaoIdAndNomeIgnoreCaseAndStatus(
                idOrganizacao,
                nome,
                StatusEnum.ATIVO
        )) {
            throw new ValidacaoException("Empresa ja cadastrada.");
        }
    }

    private void validarNomeDisponivelParaAtualizacao(
            Long idOrganizacao,
            String nome,
            Long idEmpresa
    ) {
        if (repository.existsByOrganizacaoIdAndNomeIgnoreCaseAndStatusAndIdNot(
                idOrganizacao,
                nome,
                StatusEnum.ATIVO,
                idEmpresa
        )) {
            throw new ValidacaoException("Empresa ja cadastrada.");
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

    private void validarTipoDocumentoFiscalCompativel(
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal
    ) {
        if (
                tipoDocumentoFiscal == null ||
                !paisTipoDocumentoFiscalRepository
                        .existsAtivoPorPaisETipoDocumentoFiscal(
                                pais,
                                tipoDocumentoFiscal.name(),
                                StatusEnum.ATIVO
                        )
        ) {
            throw new ValidacaoException(
                    "Tipo de documento fiscal nao compativel com o pais informado."
            );
        }
    }

    private void validarDocumentoFiscalDisponivel(
            Long idOrganizacao,
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal
    ) {
        if (repository
                .existsByOrganizacaoIdAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatus(
                        idOrganizacao,
                        pais,
                        tipoDocumentoFiscal,
                        documentoFiscal,
                        StatusEnum.ATIVO
                )) {
            throw new ValidacaoException(
                    "Documento fiscal ja cadastrado para esta organizacao."
            );
        }
    }

    private void validarDocumentoFiscalDisponivelParaAtualizacao(
            Long idOrganizacao,
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal,
            Long idEmpresa
    ) {
        if (repository
                .existsByOrganizacaoIdAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatusAndIdNot(
                        idOrganizacao,
                        pais,
                        tipoDocumentoFiscal,
                        documentoFiscal,
                        StatusEnum.ATIVO,
                        idEmpresa
                )) {
            throw new ValidacaoException(
                    "Documento fiscal ja cadastrado para esta organizacao."
            );
        }
    }

    private EmpresaModel buscarEmpresaControladora(
            Long idEmpresaControladora,
            Long idOrganizacao
    ) {
        if (idEmpresaControladora == null) {
            return null;
        }

        return repository
                .findByIdAndOrganizacaoIdAndStatus(
                        idEmpresaControladora,
                        idOrganizacao,
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Empresa controladora nao encontrada ou removida."
                        )
                );
    }

    private EmpresaModel buscarEmpresaControladoraParaAtualizacao(
            Long idEmpresaControladora,
            Long idOrganizacao,
            Long idEmpresa
    ) {
        if (idEmpresaControladora == null) {
            return null;
        }

        if (idEmpresaControladora.equals(idEmpresa)) {
            throw new ValidacaoException(
                    "Empresa nao pode ser controladora dela mesma."
            );
        }

        return buscarEmpresaControladora(
                idEmpresaControladora,
                idOrganizacao
        );
    }

    private void validarAusenciaDeEmpresasControladas(
            EmpresaModel empresa
    ) {
        if (repository.existsByOrganizacaoIdAndIdEmpresaControladoraAndStatus(
                empresa.getOrganizacao().getId(),
                empresa.getId(),
                StatusEnum.ATIVO
        )) {
            throw new ValidacaoException(
                    "Empresa possui empresas controladas ativas e nao pode ser removida."
            );
        }
    }

    private void validarAusenciaDeEstabelecimentos(EmpresaModel empresa) {
        if (estabelecimentoRepository.existsByEmpresaIdAndStatus(
                empresa.getId(),
                StatusEnum.ATIVO
        )) {
            throw new ValidacaoException(
                    "Empresa possui estabelecimentos ativos e nao pode ser removida."
            );
        }
    }

    private void validarAusenciaDeUsuarios(EmpresaModel empresa) {
        if (usuarioEmpresaRepository.existsByEmpresaIdAndStatus(
                empresa.getId(),
                StatusEnum.ATIVO
        )) {
            throw new ValidacaoException(
                    "Empresa possui usuarios vinculados e nao pode ser removida."
            );
        }
    }

    private EmpresaModel buscarEmpresaAtiva(Long id) {
        Long idOrganizacao = contextoOrganizacao.getIdOrganizacao();

        return repository
                .findByIdAndOrganizacaoIdAndStatus(
                        id,
                        idOrganizacao,
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Empresa nao encontrada ou removida."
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

    private String normalizarDocumentoFiscal(String documentoFiscal) {
        return documentoFiscal == null
                ? null
                : documentoFiscal.replaceAll("\\D", "");
    }
}