package com.empresa.erp.domain.acesso.abrangencia.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

/**
 * Encaminha a validação do destinatário ao responsável
 * pelo tipo de abrangência.
 *
 * Não autoriza o solicitante a atribuir perfis.
 * Não verifica a compatibilidade das permissões do perfil.
 */
@Component
public class RegistroValidadoresDestinatarioAbrangencia {

    private final Map<String, ValidadorDestinatarioAbrangencia>
            validadores;

    public RegistroValidadoresDestinatarioAbrangencia(
            List<ValidadorDestinatarioAbrangencia> implementacoes
    ) {
        Map<String, ValidadorDestinatarioAbrangencia> registrados =
                new HashMap<>();

        for (ValidadorDestinatarioAbrangencia validador
                : implementacoes) {
            String tipo = validador.tipo();

            if (tipo == null
                    || !tipo.matches("[A-Z][A-Z0-9_]{0,49}")) {
                throw new IllegalStateException(
                        "Validador de destinatario com codigo "
                                + "de abrangencia invalido: "
                                + validador.getClass().getName()
                );
            }

            ValidadorDestinatarioAbrangencia anterior =
                    registrados.putIfAbsent(tipo, validador);

            if (anterior != null) {
                throw new IllegalStateException(
                        "Mais de um validador de destinatario "
                                + "registrado para a abrangencia: "
                                + tipo
                );
            }
        }

        this.validadores = Map.copyOf(registrados);
    }

    /**
     * Valida o acesso operacional do destinatário.
     *
     * idUsuario identifica a identidade global do usuário.
     * A ausência de validador bloqueia a operação.
     */
    public void validarDestinatario(
            Long idUsuario,
            ReferenciaAbrangencia referencia
    ) {
        if (idUsuario == null || idUsuario <= 0) {
            throw new ValidacaoException(
                    "Usuario destinatario invalido."
            );
        }

        if (referencia == null) {
            throw new ValidacaoException(
                    "Referencia de abrangencia obrigatoria."
            );
        }

        ValidadorDestinatarioAbrangencia validador =
                validadores.get(referencia.tipo());

        if (validador == null) {
            throw new AccessDeniedException(
                    "Acesso negado."
            );
        }

        validador.validarDestinatario(
                idUsuario,
                referencia
        );
    }
}