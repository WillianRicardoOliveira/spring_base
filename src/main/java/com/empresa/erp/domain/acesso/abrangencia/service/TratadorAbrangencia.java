package com.empresa.erp.domain.acesso.abrangencia.service;

import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

/**
 * Contrato para validar um tipo de abrangência.
 *
 * Cada implementação atende a um único código de tipo.
 * A validação do alvo não representa concessão de acesso.
 */
public interface TratadorAbrangencia {

    /**
     * Retorna o código estável atendido pela implementação.
     *
     * Deve seguir o formato aceito por ReferenciaAbrangencia.
     */
    String tipo();

    /**
     * Valida se:
     * - a referência pertence ao tipo deste tratador;
     * - o alvo existe;
     * - o alvo pertence à organização informada;
     * - o alvo e seus responsáveis hierárquicos estão ativos.
     *
     * Para ORGANIZACAO, o identificador do alvo deve ser
     * igual ao identificador da organização.
     *
     * Deve rejeitar referências inválidas sem revelar
     * informações de outras organizações.
     *
     * Não verifica permissões do usuário e não substitui
     * a validação do contexto organizacional autenticado.
     */
    void validarAlvo(ReferenciaAbrangencia referencia);
}