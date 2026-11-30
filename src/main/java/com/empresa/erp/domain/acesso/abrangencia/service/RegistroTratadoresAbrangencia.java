package com.empresa.erp.domain.acesso.abrangencia.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

/**
 * Localiza o tratador responsável por cada tipo de abrangência.
 *
 * Não concede permissões nem substitui a validação
 * do contexto organizacional e do acesso operacional.
 */
@Component
public class RegistroTratadoresAbrangencia {

    private final Map<String, TratadorAbrangencia> tratadores;

    public RegistroTratadoresAbrangencia(
            List<TratadorAbrangencia> implementacoes
    ) {
        Map<String, TratadorAbrangencia> registrados =
                new HashMap<>();

        for (TratadorAbrangencia tratador : implementacoes) {
            String tipo = tratador.tipo();

            if (tipo == null
                    || !tipo.matches("[A-Z][A-Z0-9_]{0,49}")) {
                throw new IllegalStateException(
                        "Tratador com codigo de abrangencia invalido: "
                                + tratador.getClass().getName()
                );
            }

            TratadorAbrangencia anterior =
                    registrados.putIfAbsent(tipo, tratador);

            if (anterior != null) {
                throw new IllegalStateException(
                        "Mais de um tratador registrado para "
                                + "a abrangencia: " + tipo
                );
            }
        }

        this.tratadores = Map.copyOf(registrados);
    }

    /**
     * Encaminha a referência ao tratador correspondente.
     *
     * Tipo desconhecido é rejeitado, sem fallback.
     * Uma validação bem-sucedida não significa autorização.
     */
    public void validarAlvo(
            ReferenciaAbrangencia referencia
    ) {
        if (referencia == null) {
            throw new ValidacaoException(
                    "Referencia de abrangencia obrigatoria."
            );
        }

        TratadorAbrangencia tratador =
                tratadores.get(referencia.tipo());

        if (tratador == null) {
            throw new ValidacaoException(
                    "Tipo de abrangencia nao suportado."
            );
        }

        tratador.validarAlvo(referencia);
    }
}