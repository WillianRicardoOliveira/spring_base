package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.ArquivoProtegido;

/** Chaves AES versionadas fornecidas por volume de segredos externo, somente leitura. */
@ConditionalOnProperty(name = "app.tenant.provisionamento.convite.chave-fonte", havingValue = "arquivo-protegido")
class ConfiguracaoChaveConviteProtegida {
    private static final String PREFIXO = "app.tenant.provisionamento.convite.chave-";

    @Bean
    ChaveConviteProvisionamentoPort chaveConviteProvisionamentoProtegida(Environment ambiente) {
        Path diretorio = Path.of(ambiente.getRequiredProperty(PREFIXO + "diretorio"));
        Path evidencias = Path.of(ambiente.getRequiredProperty("app.tenant.provisionamento.observacao.registro-diretorio"));
        String vigente = ambiente.getRequiredProperty(PREFIXO + "versao-vigente");
        Set<String> versoes = Binder.get(ambiente).bind(PREFIXO + "versoes-autorizadas", Bindable.setOf(String.class))
                .orElseThrow(ConfiguracaoChaveConviteProtegida::indisponivel);
        ArquivoProtegido.conferirDiretorioExterno(diretorio);
        if (diretorio.startsWith(evidencias) || evidencias.startsWith(diretorio)
                || !versoes.contains(vigente)
                || versoes.stream().anyMatch(versao -> !versao.matches("[A-Za-z0-9_-]{1,100}"))) {
            throw indisponivel();
        }
        var fonte = new ChaveConviteProvisionamentoPort() {
            @Override
            public Chave vigente() {
                return new Chave(vigente, autorizada(vigente).orElseThrow(
                        ConfiguracaoChaveConviteProtegida::indisponivel));
            }

            @Override
            public Optional<SecretKey> autorizada(String versao) {
                if (versao == null || !versoes.contains(versao)) {
                    return Optional.empty();
                }
                ArquivoProtegido.conferirDiretorioExterno(diretorio);
                byte[] bytes;
                try {
                    bytes = ArquivoProtegido.lerProtegido(diretorio.resolve(versao + ".aes"), 32);
                } catch (IOException falha) {
                    throw indisponivel();
                }
                try {
                    if (bytes.length != 32) {
                        throw indisponivel();
                    }
                    return Optional.of(new SecretKeySpec(bytes, "AES"));
                } finally {
                    Arrays.fill(bytes, (byte) 0);
                }
            }
        };
        fonte.vigente();
        return fonte;
    }

    private static IllegalStateException indisponivel() {
        return new IllegalStateException("Chave externa de convite indisponível ou configuração inválida.");
    }
}
