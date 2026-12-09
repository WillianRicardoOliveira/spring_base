package com.empresa.erp.core.tenant.conexao;

/** Resgate restrito ao contexto validado da plataforma. */
public interface ResgateConviteProvisionamentoPort {

    boolean consultar(long operacao, String subdominio, String token);

    boolean reconciliarAceite(long tenantId, long operacao, String subdominio, long geracaoEsperada);

    boolean aceitar(long operacao, String subdominio, String token, String senha);
}
