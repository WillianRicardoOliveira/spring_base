package com.empresa.erp.domain.acesso.abrangencia.service;

import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

/**
 * Contrato para verificar o acesso operacional do usuário
 * autenticado a um tipo de abrangência.
 *
 * Não verifica a permissão de uma ação, como editar ou excluir.
 */
public interface ValidadorAcessoOperacionalAbrangencia {

    /**
     * Retorna o código estável do tipo atendido.
     */
    String tipo();

    /**
     * Verifica o acesso operacional do usuário autenticado.
     *
     * A implementação deve:
     * - rejeitar referência nula ou de outro tipo;
     * - exigir correspondência com a organização do contexto;
     * - obter o usuário pelo mecanismo de autenticação existente;
     * - exigir os vínculos ativos aplicáveis à abrangência;
     * - rejeitar acessos inválidos sem expor dados de outra
     *   organização.
     *
     * Não deve alterar o contexto, criar vínculos ou conceder
     * acesso por existir uma atribuição de perfil.
     *
     * Empresa e estabelecimento devem reutilizar as validações
     * disponíveis no AcessoOperacionalService.
     */
    void validarAcesso(ReferenciaAbrangencia referencia);
}