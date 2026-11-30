package com.empresa.erp.domain.acesso.abrangencia.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

/**
 * Seleciona o resolvedor de herança pelo tipo do recurso.
 *
 * Verifica a integridade estrutural do resultado.
 * Não concede acesso nem verifica permissões de ações.
 */
@Component
public class RegistroResolvedoresHerancaAbrangencia {

    private final Map<String, ResolvedorHerancaAbrangencia> resolvedores;

    public RegistroResolvedoresHerancaAbrangencia(
            List<ResolvedorHerancaAbrangencia> implementacoes
    ) {
        Map<String, ResolvedorHerancaAbrangencia> registrados =
                new HashMap<>();

        for (ResolvedorHerancaAbrangencia resolvedor
                : implementacoes) {
            String tipo = resolvedor.tipo();

            if (tipo == null
                    || !tipo.matches("[A-Z][A-Z0-9_]{0,49}")) {
                throw new IllegalStateException(
                        "Resolvedor com codigo de abrangencia invalido: "
                                + resolvedor.getClass().getName()
                );
            }

            ResolvedorHerancaAbrangencia anterior =
                    registrados.putIfAbsent(tipo, resolvedor);

            if (anterior != null) {
                throw new IllegalStateException(
                        "Mais de um resolvedor de heranca registrado "
                                + "para a abrangencia: " + tipo
                );
            }
        }

        this.resolvedores = Map.copyOf(registrados);
    }

    /**
     * Retorna as abrangências de concessão aplicáveis ao recurso.
     *
     * Tipo desconhecido ou resultado inconsistente é rejeitado.
     * Não existe herança padrão ou retorno parcial.
     */
    public Set<ReferenciaAbrangencia> resolver(
            ReferenciaAbrangencia recurso
    ) {
        if (recurso == null) {
            throw new ValidacaoException(
                    "Referencia de abrangencia obrigatoria."
            );
        }

        ResolvedorHerancaAbrangencia resolvedor =
                resolvedores.get(recurso.tipo());

        if (resolvedor == null) {
            throw new ValidacaoException(
                    "Tipo de abrangencia nao suportado."
            );
        }

        Set<ReferenciaAbrangencia> resultado =
                resolvedor.resolver(recurso);

        validarResultado(recurso, resultado);

        return Set.copyOf(resultado);
    }

    private void validarResultado(
            ReferenciaAbrangencia recurso,
            Set<ReferenciaAbrangencia> resultado
    ) {
        if (resultado == null || resultado.isEmpty()) {
            throw herancaInvalida();
        }

        for (ReferenciaAbrangencia referencia : resultado) {
            if (referencia == null) {
                throw herancaInvalida();
            }

            if (!recurso.idOrganizacao().equals(
                    referencia.idOrganizacao()
            )) {
                throw herancaInvalida();
            }

            if (!resolvedores.containsKey(referencia.tipo())) {
                throw herancaInvalida();
            }
        }

        if (!resultado.contains(recurso)) {
            throw herancaInvalida();
        }
    }

    private IllegalStateException herancaInvalida() {
        return new IllegalStateException(
                "Resolvedor retornou uma heranca de abrangencia invalida."
        );
    }
}