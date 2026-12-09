package com.empresa.erp.core.tenant.conexao;

import java.util.Set;

import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;

/** Importação explícita para os ambientes com integração gerenciada instalada. */
public class ConfiguracaoCredenciaisTenantGerenciadas {

    @Bean
    ResolvedorCredencialBancoTenantPort resolvedorCredencialBancoTenantGerenciado(
            Environment ambiente, FonteCredenciaisTenantGerenciadasPort fonte) {
        String[] perfis = ambiente.getActiveProfiles();
        if (perfis.length != 1 || !Set.of("homologacao", "prod").contains(perfis[0])) {
            throw new IllegalStateException("A composicao gerenciada exige perfil unico homologacao ou prod.");
        }
        return exigirEscopo(fonte, Escopo.RUNTIME);
    }

    static ResolvedorCredencialBancoTenantPort exigirEscopo(FonteCredenciaisTenantGerenciadasPort fonte, Escopo escopo) {
        ResolvedorCredencialBancoTenantPort resolvedor = fonte.obter(escopo);
        if (resolvedor == null || resolvedor instanceof ResolvedorCredencialBancoTenantDpapi) {
            throw new IllegalStateException("Fonte gerenciada de credenciais ausente ou impropria para o escopo.");
        }
        return resolvedor;
    }
}
