package com.empresa.erp.domain.acesso.abrangencia.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.abrangencia.repository.PermissaoAbrangenciaRepository;
import com.empresa.erp.domain.acesso.perfil.model.PerfilModel;
import com.empresa.erp.domain.acesso.perfil.repository.PerfilRepository;
import com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum;
import com.empresa.erp.domain.base.model.StatusEnum;

import lombok.RequiredArgsConstructor;

/**
 * Valida a compatibilidade de um perfil com uma abrangência.
 *
 * Deve participar da mesma transação que grava a atribuição.
 * Não autoriza o administrador nem valida os vínculos
 * operacionais do usuário destinatário.
 */
@Service
@org.springframework.beans.factory.annotation.Qualifier("tenantTransactionManager")
@RequiredArgsConstructor
public class CompatibilidadePerfilAbrangenciaService {

    private static final String TIPO_ORGANIZACAO = "ORGANIZACAO";

    private final ContextoOrganizacao contextoOrganizacao;

    private final PerfilRepository perfilRepository;

    private final ValidacaoAbrangenciaService
            validacaoAbrangenciaService;

    private final PermissaoAbrangenciaRepository
            permissaoAbrangenciaRepository;

    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.MANDATORY)
    public PerfilModel validarParaAtribuicao(
            Long idPerfil,
            ReferenciaAbrangencia abrangencia
    ) {
        if (idPerfil == null || idPerfil <= 0) {
            throw new ValidacaoException(
                    "Perfil invalido."
            );
        }

        if (abrangencia == null) {
            throw new ValidacaoException(
                    "Referencia de abrangencia obrigatoria."
            );
        }

        Long idOrganizacao =
                contextoOrganizacao.getIdOrganizacao();

        if (!idOrganizacao.equals(
                abrangencia.idOrganizacao()
        )) {
            throw new AccessDeniedException(
                    "Acesso negado."
            );
        }

        PerfilModel perfil = perfilRepository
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

        validacaoAbrangenciaService
                .validarAlvoNoContexto(abrangencia);

        if (perfil.isAdministradorSistema()
                && !TIPO_ORGANIZACAO.equals(
                        abrangencia.tipo()
                )) {
            throw new ValidacaoException(
                    "O perfil administrador do sistema exige "
                            + "abrangencia organizacional."
            );
        }

        var incompativeis = permissaoAbrangenciaRepository
                .listarPermissoesIncompativeisDoPerfil(
                        perfil.getId(),
                        idOrganizacao,
                        abrangencia.tipo(),
                        EscopoPermissaoEnum.ORGANIZACAO,
                        StatusEnum.ATIVO
                );

        if (!incompativeis.isEmpty()) {
            throw new ValidacaoException(
                    "O perfil possui permissoes incompativeis "
                            + "com a abrangencia informada."
            );
        }

        return perfil;
    }
}