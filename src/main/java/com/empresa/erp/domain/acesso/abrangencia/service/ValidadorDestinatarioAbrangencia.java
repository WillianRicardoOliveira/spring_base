package com.empresa.erp.domain.acesso.abrangencia.service;

import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

/**
 * Contrato para validar o acesso operacional do usuário
 * destinatário de uma atribuição de perfil.
 *
 * Não autoriza o solicitante a atribuir perfis.
 * Não verifica a compatibilidade das permissões do perfil.
 */
public interface ValidadorDestinatarioAbrangencia {

    /**
     * Retorna o código estável do tipo atendido.
     */
    String tipo();

    /**
     * Valida o acesso do destinatário à abrangência informada.
     *
     * idUsuario identifica a identidade global do usuário,
     * e não o vínculo usuario_organizacao.
     *
     * A implementação deve:
     * - rejeitar identificador nulo ou não positivo;
     * - rejeitar referência nula ou de outro tipo;
     * - exigir a organização do contexto atual;
     * - validar a existência e a situação do alvo;
     * - exigir usuário e vínculo organizacional ativos;
     * - exigir os acessos operacionais aplicáveis ao tipo.
     *
     * Empresa e estabelecimento devem reutilizar os métodos
     * para usuário explícito do AcessoOperacionalService,
     * respeitando a regra todosEstabelecimentos.
     *
     * Não deve alterar o contexto, criar vínculos ou conceder
     * acesso automaticamente.
     *
     * Deve lançar uma exceção quando a validação falhar.
     */
    void validarDestinatario(
            Long idUsuario,
            ReferenciaAbrangencia referencia
    );
}