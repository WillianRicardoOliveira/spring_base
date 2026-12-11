package com.empresa.erp.core.tenant.conexao;



/** Registro efêmero inicializado pelo operador da execução local; sem acesso externo. */
final class MemoriaRuntimeAdocaoDev implements ResolvedorCredencialBancoTenantPort {
    private final java.util.concurrent.ConcurrentMap<String, CredencialBancoTenant> credenciais =
            new java.util.concurrent.ConcurrentHashMap<>();

    public void admitir(String referencia, CredencialBancoTenant credencial) {
        if (credencial == null
                || !(("dpt:dev:63268:runtime:a".equals(referencia) && "dpt_dev_rt_a".equals(credencial.usuario()))
                    || ("dpt:dev:63268:runtime:b".equals(referencia) && "dpt_dev_rt_b".equals(credencial.usuario())))) {
            throw new IllegalArgumentException("Credencial local fora do escopo de adoção.");
        }
        if (credenciais.putIfAbsent(referencia, credencial) != null) {
            throw new IllegalStateException("Credencial da execução já fixada.");
        }
    }

    @Override
    public java.util.Optional<CredencialBancoTenant> resolver(String referencia) {
        return referencia == null ? java.util.Optional.empty()
                : java.util.Optional.ofNullable(credenciais.get(referencia));
    }

    @Override
    public boolean confirmarAutorizacao(String referencia, String versao) {
        return resolver(referencia).filter(credencial -> credencial.identificadorVersao().equals(versao)).isPresent();
    }
}

