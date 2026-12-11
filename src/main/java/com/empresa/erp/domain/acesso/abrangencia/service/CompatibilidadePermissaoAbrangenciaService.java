package com.empresa.erp.domain.acesso.abrangencia.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.domain.acesso.abrangencia.repository.AtribuicaoAbrangenciaRepository;
import com.empresa.erp.domain.acesso.abrangencia.repository.PermissaoAbrangenciaRepository;
import com.empresa.erp.domain.acesso.perfil.repository.PerfilRepository;
import com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum;
import com.empresa.erp.domain.acesso.permissao.model.PermissaoModel;
import com.empresa.erp.domain.base.model.StatusEnum;

import lombok.RequiredArgsConstructor;

/**
 * Valida a compatibilidade de uma permissão com as
 * abrangências já utilizadas nas atribuições de um perfil.
 *
 * Deve participar da mesma transação que grava ou reativa
 * o vínculo perfil-permissão.
 *
 * A permissão deve ter sido carregada pelo backend.
 * Não substitui a autorização para administrar o perfil.
 */
@Service
@org.springframework.beans.factory.annotation.Qualifier("tenantTransactionManager")
@RequiredArgsConstructor
public class CompatibilidadePermissaoAbrangenciaService {

    private final ContextoOrganizacao contextoOrganizacao;

    private final PerfilRepository perfilRepository;

    private final AtribuicaoAbrangenciaRepository
            atribuicaoAbrangenciaRepository;

    private final PermissaoAbrangenciaRepository
            permissaoAbrangenciaRepository;

    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.MANDATORY)
    public void validarParaVinculo(
            Long idPerfil,
            PermissaoModel permissao
    ) {
        if (idPerfil == null || idPerfil <= 0) {
            throw new ValidacaoException(
                    "Perfil invalido."
            );
        }

        if (permissao == null
                || permissao.getId() == null
                || permissao.getId() <= 0
                || permissao.getChave() == null
                || permissao.getChave().isBlank()
                || permissao.getEscopo()
                        != EscopoPermissaoEnum.ORGANIZACAO
                || permissao.getStatus() != StatusEnum.ATIVO) {
            throw new ValidacaoException(
                    "Permissao organizacional ativa obrigatoria."
            );
        }

        Long idOrganizacao =
                contextoOrganizacao.getIdOrganizacao();

        perfilRepository
                .buscarPorIdEOrganizacaoEStatusParaAtualizacao(
                        idPerfil,
                        idOrganizacao,
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Perfil nao encontrado ou inativo."
                        )
                );

        var tipos = atribuicaoAbrangenciaRepository
                .listarTiposDasAtribuicoesNaoRemovidas(
                        idPerfil,
                        idOrganizacao,
                        StatusEnum.REMOVIDO
                );

        for (String tipo : tipos) {
            boolean compativel =
                    permissaoAbrangenciaRepository
                            .permiteAtribuicao(
                                    permissao.getChave(),
                                    tipo,
                                    EscopoPermissaoEnum.ORGANIZACAO,
                                    StatusEnum.ATIVO
                            );

            if (!compativel) {
                throw new ValidacaoException(
                        "A permissao e incompativel com "
                                + "as abrangencias utilizadas "
                                + "nas atribuicoes do perfil."
                );
            }
        }
    }
}