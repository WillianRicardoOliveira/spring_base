package com.empresa.erp.domain.acesso.abrangencia.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

/**
 * Encaminha a validação de acesso operacional
 * ao validador responsável pelo tipo de abrangência.
 *
 * Não verifica permissões de ações.
 */
@Component
public class RegistroValidadoresAcessoAbrangencia {

    private final Map<String, ValidadorAcessoOperacionalAbrangencia>
            validadores;

    public RegistroValidadoresAcessoAbrangencia(
            List<ValidadorAcessoOperacionalAbrangencia> implementacoes
    ) {
        Map<String, ValidadorAcessoOperacionalAbrangencia> registrados =
                new HashMap<>();

        for (ValidadorAcessoOperacionalAbrangencia validador
                : implementacoes) {
            String tipo = validador.tipo();

            if (tipo == null
                    || !tipo.matches("[A-Z][A-Z0-9_]{0,49}")) {
                throw new IllegalStateException(
                        "Validador com codigo de abrangencia invalido: "
                                + validador.getClass().getName()
                );
            }

            ValidadorAcessoOperacionalAbrangencia anterior =
                    registrados.putIfAbsent(tipo, validador);

            if (anterior != null) {
                throw new IllegalStateException(
                        "Mais de um validador de acesso registrado "
                                + "para a abrangencia: " + tipo
                );
            }
        }

        this.validadores = Map.copyOf(registrados);
    }

    /**
     * Valida o acesso operacional do usuário autenticado.
     *
     * A ausência de validador bloqueia o acesso.
     * Não existe abrangência padrão ou fallback.
     */
    public void validarAcesso(
            ReferenciaAbrangencia referencia
    ) {
        if (referencia == null) {
            throw new ValidacaoException(
                    "Referencia de abrangencia obrigatoria."
            );
        }

        ValidadorAcessoOperacionalAbrangencia validador =
                validadores.get(referencia.tipo());

        if (validador == null) {
            throw new AccessDeniedException(
                    "Acesso negado."
            );
        }

        validador.validarAcesso(referencia);
    }
}