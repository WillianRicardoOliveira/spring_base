package com.empresa.erp.domain.acesso.abrangencia.record;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.model.AbrangenciaAcessoEnum;

/**
 * Representa a abrangência de uma atribuição ou recurso.
 *
 * Valida somente a combinação dos identificadores.
 * Existência, pertencimento, situação e autorização
 * devem ser verificados pelos serviços responsáveis.
 */
public record AbrangenciaAcesso(
        AbrangenciaAcessoEnum abrangencia,
        Long idOrganizacao,
        Long idEmpresa,
        Long idEstabelecimento
) {

    public AbrangenciaAcesso {
        if (abrangencia == null) {
            throw new ValidacaoException(
                    "Abrangencia obrigatoria."
            );
        }

        validarIdObrigatorio(
                idOrganizacao,
                "Organizacao invalida."
        );

        switch (abrangencia) {
            case ORGANIZACAO -> {
                if (idEmpresa != null
                        || idEstabelecimento != null) {
                    throw new ValidacaoException(
                            "Abrangencia organizacional nao permite "
                                    + "empresa ou estabelecimento."
                    );
                }
            }

            case EMPRESA -> {
                validarIdObrigatorio(
                        idEmpresa,
                        "Empresa invalida."
                );

                if (idEstabelecimento != null) {
                    throw new ValidacaoException(
                            "Abrangencia empresarial nao permite "
                                    + "estabelecimento."
                    );
                }
            }

            case ESTABELECIMENTO -> {
                validarIdObrigatorio(
                        idEmpresa,
                        "Empresa invalida."
                );

                validarIdObrigatorio(
                        idEstabelecimento,
                        "Estabelecimento invalido."
                );
            }
        }
    }

    private static void validarIdObrigatorio(
            Long id,
            String mensagem
    ) {
        if (id == null || id <= 0) {
            throw new ValidacaoException(mensagem);
        }
    }
}