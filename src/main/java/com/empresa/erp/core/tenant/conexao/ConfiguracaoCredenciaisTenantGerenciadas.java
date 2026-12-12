package com.empresa.erp.core.tenant.conexao;

import java.util.Optional;
import java.util.Set;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;

/** Importação explícita para os ambientes com integração gerenciada instalada. */
public class ConfiguracaoCredenciaisTenantGerenciadas {

    @Bean
    @ConditionalOnProperty(name = "app.tenant.credenciais.fornecedor")
    ResolvedorCredencialBancoTenantPort resolvedorCredencialBancoTenantGerenciado(
            Environment ambiente, FonteCredenciaisTenantGerenciadasPort fonte) {
        String[] perfis = ambiente.getActiveProfiles();
        boolean volumeLocal = "volume-protegido".equals(ambiente.getProperty("app.tenant.credenciais.fornecedor"));
        var perfisPermitidos = volumeLocal ? Set.of("dev") : Set.of("homologacao", "prod");
        if (perfis.length != 1 || !perfisPermitidos.contains(perfis[0])) {
            throw new IllegalStateException("A composicao de credenciais exige um perfil unico compativel com o fornecedor.");
        }
        return exigirEscopo(fonte, Escopo.RUNTIME);
    }

    @Bean
    @Profile("local")
    @ConditionalOnProperty(name = "app.tenant.destinos.somente-plataforma", havingValue = "true")
    ResolvedorCredencialBancoTenantPort resolvedorSemAcessoEmpresarial(
            Environment ambiente, PoliticaDestinoTenantProperties politicaDestino) {
        String[] perfis = ambiente.getActiveProfiles();
        if (perfis.length != 1 || !"local".equals(perfis[0])
                || ambiente.containsProperty("app.tenant.credenciais.fornecedor")) {
            throw new IllegalStateException("Modo somente plataforma exige o perfil local sem fornecedor empresarial.");
        }

        return new ResolvedorCredencialBancoTenantPort() {
            @Override
            public Optional<CredencialBancoTenant> resolver(String referenciaSegredo) {
                return Optional.empty();
            }

            @Override
            public boolean confirmarAutorizacao(String referenciaSegredo, String identificadorVersao) {
                return false;
            }
        };
    }

    static ResolvedorCredencialBancoTenantPort exigirEscopo(FonteCredenciaisTenantGerenciadasPort fonte, Escopo escopo) {
        ResolvedorCredencialBancoTenantPort resolvedor = fonte.obter(escopo);
        if (resolvedor == null || resolvedor instanceof ResolvedorCredencialBancoTenantDpapi) {
            throw new IllegalStateException("Fonte gerenciada de credenciais ausente ou impropria para o escopo.");
        }
        return resolvedor;
    }
}
