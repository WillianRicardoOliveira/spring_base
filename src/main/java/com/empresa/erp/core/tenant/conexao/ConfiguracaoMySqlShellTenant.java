package com.empresa.erp.core.tenant.conexao;

import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
class ConfiguracaoMySqlShellTenant {
    private static final String PREFIXO_BACKUP = "app.tenant.backup.mysql-shell.";
    private static final String PREFIXO_RESTAURACAO = "app.tenant.restauracao.mysql-shell.";

    @Bean
    CoberturaChecksumsMySqlShellTenant.ContratoVersao contratoChecksumsMySqlShellTenant() {
        return new CoberturaChecksumsMySqlShellTenant.Shell8410();
    }

    @Bean
    @Profile("!backup")
    @ConditionalOnProperty(prefix = "app.tenant.restauracao.mysql-shell", name = "habilitado", havingValue = "true")
    FontesMySqlShellTenant fontesMySqlShellTenant(FontesMySqlShellTenant.Origem origem,
            FontesMySqlShellTenant.Candidato candidato, FontesMySqlShellTenant.Restauracao restauracao) {
        return new FontesMySqlShellTenant(origem, candidato, restauracao);
    }

    @Bean
    @Profile("!backup")
    @ConditionalOnProperty(prefix = "app.tenant.restauracao.mysql-shell", name = "habilitado", havingValue = "true")
    AdaptadorMySqlShellTenant adaptadorMySqlShellTenant(Environment ambiente,
            FontesMySqlShellTenant fontes,
            CoberturaChecksumsMySqlShellTenant.ContratoVersao contrato) {
        var configuracao = configuracao(ambiente, PREFIXO_RESTAURACAO);
        var cobertura = new CoberturaChecksumsMySqlShellTenant(
                configuracao.versao(), configuracao.binarioSha256(), contrato);
        return new AdaptadorMySqlShellTenant(configuracao, fontes, cobertura, fontes);
    }

    @Bean
    @Profile("backup")
    @ConditionalOnProperty(prefix = "app.tenant.backup.mysql-shell", name = "habilitado", havingValue = "true")
    FontesMySqlShellTenant fontesBackupMySqlShellTenant(FontesMySqlShellTenant.Origem origem) {
        return new FontesMySqlShellTenant(origem);
    }

    @Bean
    @Profile("backup")
    @ConditionalOnProperty(prefix = "app.tenant.backup.mysql-shell", name = "habilitado", havingValue = "true")
    AdaptadorMySqlShellTenant adaptadorBackupMySqlShellTenant(Environment ambiente,
            @Qualifier("fontesBackupMySqlShellTenant") FontesMySqlShellTenant fontes,
            CoberturaChecksumsMySqlShellTenant.ContratoVersao contrato) {
        var configuracao = configuracao(ambiente, PREFIXO_BACKUP);
        var cobertura = new CoberturaChecksumsMySqlShellTenant(
                configuracao.versao(), configuracao.binarioSha256(), contrato);
        return new AdaptadorMySqlShellTenant(configuracao, fontes, cobertura, fontes);
    }

    @Bean
    @Profile("backup")
    @ConditionalOnProperty(prefix = "app.tenant.backup.mysql-shell", name = "habilitado", havingValue = "true")
    ExportarBackupMySqlShellTenant exportadorBackupMySqlShellTenant(
            @Qualifier("adaptadorBackupMySqlShellTenant") AdaptadorMySqlShellTenant shell,
            @Qualifier("armazenamentoBackupS3Tenant") ExportarBackupMySqlShellTenant.Armazenamento armazenamento) {
        return new ExportarBackupMySqlShellTenant(shell, armazenamento);
    }

    private static AdaptadorMySqlShellTenant.Ambiente configuracao(Environment ambiente, String prefixo) {
        return new AdaptadorMySqlShellTenant.Ambiente(
                Path.of(ambiente.getRequiredProperty(prefixo + "binario")),
                ambiente.getRequiredProperty(prefixo + "binario-sha256"),
                ambiente.getRequiredProperty(prefixo + "versao-binario"),
                Path.of(ambiente.getRequiredProperty(prefixo + "ca")),
                Path.of(ambiente.getRequiredProperty(prefixo + "diretorio")),
                ambiente.getRequiredProperty(prefixo + "limite-expandido-bytes", Long.class));
    }
}
