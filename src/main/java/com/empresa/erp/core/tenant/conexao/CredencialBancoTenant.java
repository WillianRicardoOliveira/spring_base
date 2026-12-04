package com.empresa.erp.core.tenant.conexao;

/**
 * Mantém em memória as credenciais operacionais necessárias à conexão de um
 * tenant.
 *
 * <p>Hostname, porta e nome do banco são obtidos do catálogo central validado;
 * não fazem parte desta credencial. Este objeto não deve ser persistido,
 * enviado em respostas de API ou incluído em logs.</p>
 */
public final class CredencialBancoTenant {

    private final String usuario;
    private final String senha;

    /**
     * Cria o conjunto mínimo de credenciais operacionais do tenant.
     *
     * @param usuario - Usuário operacional do banco do tenant.
     * @param senha - Senha operacional do banco do tenant.
     * @throws IllegalArgumentException Se usuário ou senha forem nulos ou vazios.
     */
    public CredencialBancoTenant(String usuario, String senha) {
        if (usuario == null || usuario.isBlank()
                || senha == null || senha.isEmpty()) {
            throw new IllegalArgumentException(
                    "Credencial operacional do tenant invalida."
            );
        }

        this.usuario = usuario;
        this.senha = senha;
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
     * Retorna uma representação sem dados da credencial.
     *
     * @return Representação redigida, sem usuário ou senha.
     */
    @Override
    public String toString() {
        return "CredencialBancoTenant[conteudo=REDACTED]";
    }
}