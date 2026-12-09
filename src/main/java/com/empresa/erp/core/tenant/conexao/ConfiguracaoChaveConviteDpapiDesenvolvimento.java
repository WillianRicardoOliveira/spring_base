package com.empresa.erp.core.tenant.conexao;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;

import javax.crypto.SecretKey;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/** Importação explícita para Windows de desenvolvimento. */
@Profile("dev")
public class ConfiguracaoChaveConviteDpapiDesenvolvimento {

    private static final String PREFIXO = "app.tenant.provisionamento.convite.chaves-dpapi.";
    private static final String REFERENCIA = "dpt:convite:aes-gcm";

    @Bean
    ChaveConviteProvisionamentoPort chaveConviteProvisionamentoDpapi(Environment ambiente) {
        try {
            if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                    || !System.getProperty("os.name", "").startsWith("Windows")) {
                throw invalida();
            }
            Path chaves = Path.of(ambiente.getRequiredProperty(PREFIXO + "diretorio"));
            for (String propriedade : new String[]{
                    "app.tenant.credenciais-dpapi.diretorio",
                    "app.tenant.provisionamento.observacao.registro-diretorio",
                    "app.tenant.provisionamento.observacao.credenciais-diretorio",
                    "app.tenant.provisionamento.criacao.credenciais-diretorio",
                    "app.tenant.provisionamento.migration.credenciais-diretorio",
                    "app.tenant.provisionamento.convite.credenciais-diretorio"}) {
                String valor = ambiente.getProperty(propriedade);
                if (valor != null) {
                    Path outro = Path.of(valor).normalize();
                    if (chaves.startsWith(outro) || outro.startsWith(chaves)) {
                        throw invalida();
                    }
                }
            }
            var leitor = new ResolvedorCredencialBancoTenantDpapi(chaves,
                    Duration.parse(ambiente.getRequiredProperty(PREFIXO + "prazo")),
                    ambiente.getRequiredProperty(PREFIXO + "concorrencia-maxima", Integer.class));
            return new ChaveConviteProvisionamentoPort() {
                @Override
                public Chave vigente() {
                    return leitor.resolverChaveConvite(REFERENCIA, null).orElseThrow(
                            () -> new IllegalStateException("Chave vigente do convite indisponivel."));
                }

                @Override
                public Optional<SecretKey> autorizada(String versao) {
                    return versao == null ? Optional.empty()
                            : leitor.resolverChaveConvite(REFERENCIA, versao).map(Chave::material);
                }
            };
        } catch (RuntimeException falha) {
            throw invalida();
        }
    }

    private static IllegalStateException invalida() {
        return new IllegalStateException("Configuracao DPAPI da chave de convite invalida.");
    }
}
