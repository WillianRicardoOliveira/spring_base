package com.empresa.erp.domain.acesso.validacao.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.usuarioEmpresa.model.UsuarioEmpresaModel;
import com.empresa.erp.domain.acesso.usuarioEmpresa.repository.UsuarioEmpresaRepository;
import com.empresa.erp.domain.acesso.usuarioEstabelecimento.repository.UsuarioEstabelecimentoRepository;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.repository.EmpresaRepository;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;

import lombok.RequiredArgsConstructor;

@Service
@org.springframework.beans.factory.annotation.Qualifier("tenantTransactionManager")
@RequiredArgsConstructor
public class AcessoOperacionalService {

    private final ContextoOrganizacao contextoOrganizacao;
    private final UsuarioLogadoService usuarioLogadoService;
    private final EmpresaRepository empresaRepository;
    private final EstabelecimentoRepository estabelecimentoRepository;
    private final UsuarioEmpresaRepository usuarioEmpresaRepository;
    private final UsuarioEstabelecimentoRepository
            usuarioEstabelecimentoRepository;

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public EmpresaModel validarEmpresa(Long idEmpresa) {
        validarId(idEmpresa, "Empresa invalida.");

        return validarEmpresaParaUsuario(
                usuarioLogadoService.getId(),
                idEmpresa
        );
    }

    /**
     * Verifica o acesso do usuário informado à empresa
     * dentro da organização do contexto atual.
     *
     * Não autoriza o solicitante a administrar esse usuário.
     * Essa autorização deve ocorrer no fluxo chamador.
     */
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public EmpresaModel validarEmpresaParaUsuario(
            Long idUsuario,
            Long idEmpresa
    ) {
        validarId(idUsuario, "Usuario invalido.");
        validarId(idEmpresa, "Empresa invalida.");

        Long idOrganizacao =
                contextoOrganizacao.getIdOrganizacao();

        EmpresaModel empresa =
                buscarEmpresaAtiva(
                        idEmpresa,
                        idOrganizacao
                );

        buscarAcessoEmpresa(
                idUsuario,
                idOrganizacao,
                empresa.getId()
        );

        return empresa;
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public EstabelecimentoModel validarEstabelecimento(
            Long idEmpresa,
            Long idEstabelecimento
    ) {
        validarId(idEmpresa, "Empresa invalida.");
        validarId(idEstabelecimento, "Estabelecimento invalido.");

        return validarEstabelecimentoParaUsuario(
                usuarioLogadoService.getId(),
                idEmpresa,
                idEstabelecimento
        );
    }

    /**
     * Verifica o acesso do usuário informado ao estabelecimento
     * dentro da organização do contexto atual.
     *
     * Exige acesso à empresa e respeita todosEstabelecimentos.
     * Não autoriza o solicitante a administrar esse usuário.
     */
    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public EstabelecimentoModel validarEstabelecimentoParaUsuario(
            Long idUsuario,
            Long idEmpresa,
            Long idEstabelecimento
    ) {
        validarId(idUsuario, "Usuario invalido.");
        validarId(idEmpresa, "Empresa invalida.");
        validarId(idEstabelecimento, "Estabelecimento invalido.");

        Long idOrganizacao =
                contextoOrganizacao.getIdOrganizacao();

        EmpresaModel empresa =
                buscarEmpresaAtiva(
                        idEmpresa,
                        idOrganizacao
                );

        UsuarioEmpresaModel usuarioEmpresa =
                buscarAcessoEmpresa(
                        idUsuario,
                        idOrganizacao,
                        empresa.getId()
                );

        EstabelecimentoModel estabelecimento =
                buscarEstabelecimentoAtivo(
                        idEstabelecimento,
                        empresa.getId(),
                        idOrganizacao
                );

        if (Boolean.TRUE.equals(
                usuarioEmpresa.getTodosEstabelecimentos()
        )) {
            return estabelecimento;
        }

        boolean possuiAcessoAoEstabelecimento =
                usuarioEstabelecimentoRepository
                        .existsByUsuarioEmpresaIdAndEstabelecimentoIdAndStatus(
                                usuarioEmpresa.getId(),
                                estabelecimento.getId(),
                                StatusEnum.ATIVO
                        );

        if (!possuiAcessoAoEstabelecimento) {
            throw new ValidacaoException(
                    "Usuario sem acesso ao estabelecimento informado."
            );
        }

        return estabelecimento;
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

    private EstabelecimentoModel buscarEstabelecimentoAtivo(
            Long idEstabelecimento,
            Long idEmpresa,
            Long idOrganizacao
    ) {
        return estabelecimentoRepository
                .findByIdAndEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        idEstabelecimento,
                        idEmpresa,
                        idOrganizacao,
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Estabelecimento nao encontrado ou removido."
                        )
                );
    }

    private UsuarioEmpresaModel buscarAcessoEmpresa(
            Long idUsuario,
            Long idOrganizacao,
            Long idEmpresa
    ) {
        return usuarioEmpresaRepository
                .buscarAcessoOperacionalEmpresa(
                        idUsuario,
                        idOrganizacao,
                        idEmpresa,
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Usuario sem acesso a empresa informada."
                        )
                );
    }

    private void validarId(
            Long id,
            String mensagem
    ) {
        if (id == null || id <= 0) {
            throw new ValidacaoException(mensagem);
        }
    }
}