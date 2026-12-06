package com.empresa.erp.core.tenant.conexao;

/**
 * Mantém em memória as credenciais operacionais necessárias à conexão de um
 * tenant e identifica, sem revelar seu conteúdo, a geração correspondente.
 *
 * <p>Hostname, porta e nome do banco são obtidos do catálogo central validado;
 * não fazem parte desta credencial. O identificador da versão é opaco e serve
 * somente para confirmar sua autorização junto à fonte confiável. Sua
 * existência no gerenciador de segredos não comprova autorização.</p>
 *
 * <p>Este objeto não deve ser persistido, enviado em respostas de API ou
 * incluído em logs. O gerenciador de pools não deve reter uma cópia adicional
 * da senha para confirmar a geração anterior.</p>
 */
public final class CredencialBancoTenant {

    private static final int TAMANHO_MAXIMO_IDENTIFICADOR_VERSAO = 255;

    private final String usuario;
    private final String senha;
    private final String identificadorVersao;

    /**
     * Cria as credenciais operacionais e identifica a geração fornecida pela
     * fonte confiável.
     *
     * @param usuario - Usuário operacional do banco do tenant.
     * @param senha - Senha operacional do banco do tenant.
     * @param identificadorVersao - Identificador opaco e não secreto da versão.
     * @throws IllegalArgumentException Se algum valor obrigatório estiver
     *         ausente, vazio ou inválido.
     */
    public CredencialBancoTenant(
            String usuario,
            String senha,
            String identificadorVersao
    ) {
        if (usuario == null
                || usuario.isBlank()
                || senha == null
                || senha.isEmpty()
                || identificadorVersao == null
                || identificadorVersao.isBlank()
                || identificadorVersao.length()
                        > TAMANHO_MAXIMO_IDENTIFICADOR_VERSAO
                || identificadorVersao.chars()
                        .anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(
                    "Credencial operacional do tenant invalida."
            );
        }

        this.usuario = usuario;
        this.senha = senha;
        this.identificadorVersao = identificadorVersao;
    }

    /**
     * Retorna o usuário para configuração interna da conexão.
     *
     * @return Usuário operacional do banco do tenant.
     */
    public String usuario() {
        return usuario;
    }

    /**
     * Retorna a senha para configuração interna da conexão.
     *
     * @return Senha operacional do banco do tenant.
     */
    public String senha() {
        return senha;
    }

    /**
     * Retorna internamente o identificador opaco da versão.
     *
     * @return Identificador não secreto da geração.
     */
    String identificadorVersao() {
        return identificadorVersao;
    }

    /**
     * Retorna uma representação sem dados da credencial ou da versão.
     *
     * @return Representação redigida.
     */
    @Override
    public String toString() {
        return "CredencialBancoTenant[conteudo=REDACTED]";
    }
}
