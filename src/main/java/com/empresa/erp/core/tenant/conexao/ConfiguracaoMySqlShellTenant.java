package com.empresa.erp.core.tenant.conexao;

import java.nio.file.Path;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.tenant.restauracao.mysql-shell", name = "habilitado", havingValue = "true")
class ConfiguracaoMySqlShellTenant {
    private static final String PREFIXO = "app.tenant.restauracao.mysql-shell.";

    @Bean
    CoberturaChecksumsMySqlShellTenant.ContratoVersao contratoChecksumsMySqlShellTenant() {
        return new CoberturaChecksumsMySqlShellTenant.Shell8410();
    }

    @Bean
    AdaptadorMySqlShellTenant adaptadorMySqlShellTenant(Environment ambiente,
            FontesMySqlShellTenant.Origem origem, FontesMySqlShellTenant.Candidato candidato,
            CoberturaChecksumsMySqlShellTenant.ContratoVersao contrato) {
        var configuracao = new AdaptadorMySqlShellTenant.Ambiente(
                Path.of(ambiente.getRequiredProperty(PREFIXO + "binario")),
                ambiente.getRequiredProperty(PREFIXO + "binario-sha256"),
                ambiente.getRequiredProperty(PREFIXO + "versao-binario"),
                Path.of(ambiente.getRequiredProperty(PREFIXO + "ca")),
                Path.of(ambiente.getRequiredProperty(PREFIXO + "diretorio")),
                ambiente.getRequiredProperty(PREFIXO + "limite-expandido-bytes", Long.class));
        var cobertura = new CoberturaChecksumsMySqlShellTenant(
                configuracao.versao(), configuracao.binarioSha256(), contrato);
        return new AdaptadorMySqlShellTenant(configuracao, new FontesMySqlShellTenant(origem, candidato), cobertura);
    }

    @Bean
    ExportarBackupMySqlShellTenant exportadorMySqlShellTenant(AdaptadorMySqlShellTenant shell,
            ExportarBackupMySqlShellTenant.Armazenamento armazenamento) {
        return new ExportarBackupMySqlShellTenant(shell, armazenamento);
    }
}
