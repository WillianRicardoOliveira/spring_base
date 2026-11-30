package com.empresa.erp.domain.acesso.abrangencia.service;

import java.util.Set;

import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

/**
 * Determina as abrangências de atribuição de perfil
 * aplicáveis a um recurso.
 *
 * Não consulta perfis nem concede permissões.
 */
public interface ResolvedorHerancaAbrangencia {

    /**
     * Retorna o código do tipo de recurso atendido.
     */
    String tipo();

    /**
     * Retorna a própria abrangência do recurso e as
     * abrangências das quais ele pode herdar concessões.
     *
     * A implementação deve:
     * - rejeitar referência nula ou de outro tipo;
     * - validar o alvo dentro do contexto organizacional;
     * - obter os relacionamentos reais no banco;
     * - retornar somente referências da mesma organização;
     * - incluir a referência do próprio recurso;
     * - retornar um conjunto imutável, sem elementos nulos;
     * - rejeitar inconsistências, sem retornar herança parcial.
     *
     * A herança é explícita para cada tipo.
     * Relações de cadastro não criam herança automaticamente.
     *
     * O resultado não representa acesso operacional
     * nem autorização para executar uma ação.
     */
    Set<ReferenciaAbrangencia> resolver(
            ReferenciaAbrangencia recurso
    );
}