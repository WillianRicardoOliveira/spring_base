package com.empresa.erp.domain.acesso.abrangencia.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.abrangencia.repository.ConcessaoAbrangenciaRepository;
import com.empresa.erp.domain.acesso.abrangencia.repository.PermissaoAbrangenciaRepository;
import com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum;
import com.empresa.erp.domain.base.model.StatusEnum;

import lombok.RequiredArgsConstructor;

/**
 * Exige uma permissão sobre a abrangência real de um recurso.
 *
 * A chave da permissão deve ser definida pelo backend.
 * A referência deve representar o recurso ou destino real.
 *
 * Regras específicas do módulo continuam obrigatórias.
 */
@Service
@RequiredArgsConstructor
public class AutorizacaoAbrangenciaService {

    private final UsuarioLogadoService usuarioLogadoService;

    private final ContextoOrganizacao contextoOrganizacao;

    private final RegistroValidadoresAcessoAbrangencia
            registroValidadores;

    private final RegistroResolvedoresHerancaAbrangencia
            registroResolvedores;

    private final PermissaoAbrangenciaRepository
            permissaoAbrangenciaRepository;

    private final ConcessaoAbrangenciaRepository
            concessaoAbrangenciaRepository;

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public void exigirPermissao(
            String chavePermissao,
            ReferenciaAbrangencia recurso
    ) {
        if (chavePermissao == null
                || chavePermissao.isBlank()) {
            throw new ValidacaoException(
                    "Chave de permissao obrigatoria."
            );
        }

        if (recurso == null) {
            throw new ValidacaoException(
                    "Referencia de abrangencia obrigatoria."
            );
        }

        Long idUsuario = usuarioLogadoService.getId();

        Long idOrganizacao =
                contextoOrganizacao.getIdOrganizacao();

        if (!idOrganizacao.equals(recurso.idOrganizacao())) {
            throw acessoNegado();
        }

        registroValidadores.validarAcesso(recurso);

        var abrangenciasAplicaveis =
                registroResolvedores.resolver(recurso);

        for (ReferenciaAbrangencia abrangencia
                : abrangenciasAplicaveis) {
            boolean atribuicaoPermitida =
                    permissaoAbrangenciaRepository.permiteAtribuicao(
                            chavePermissao,
                            abrangencia.tipo(),
                            EscopoPermissaoEnum.ORGANIZACAO,
                            StatusEnum.ATIVO
                    );

            if (!atribuicaoPermitida) {
                continue;
            }

            boolean possuiConcessao =
                    concessaoAbrangenciaRepository.existeConcessao(
                            idUsuario,
                            idOrganizacao,
                            abrangencia.tipo(),
                            abrangencia.idAlvo(),
                            chavePermissao,
                            EscopoPermissaoEnum.ORGANIZACAO,
                            StatusEnum.ATIVO
                    );

            if (possuiConcessao) {
                return;
            }
        }

        throw acessoNegado();
    }

    private AccessDeniedException acessoNegado() {
        return new AccessDeniedException(
                "Acesso negado."
        );
    }
}