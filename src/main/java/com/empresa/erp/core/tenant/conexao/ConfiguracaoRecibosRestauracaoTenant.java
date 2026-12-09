package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.ArquivoProtegido;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.tenant.restauracao.recibos", name = "habilitada", havingValue = "true")
class ConfiguracaoRecibosRestauracaoTenant {
    @Bean
    ReciboRestauracaoAssinado reciboRestauracaoAssinado(Environment ambiente) {
        try {
            String prefixo = "app.tenant.restauracao.recibos.";
            var diretorio = Path.of(ambiente.getRequiredProperty(prefixo + "diretorio"));
            if (!diretorio.isAbsolute() || !diretorio.equals(diretorio.normalize())
                    || diretorio.startsWith(Path.of("").toAbsolutePath())) {
                throw new IllegalArgumentException();
            }
            ArquivoProtegido.verificarDiretorioLeitura(diretorio);
            String codificada = ambiente.getRequiredProperty(prefixo + "chave-publica");
            String evolucao = ambiente.getProperty("app.tenant.evolucao.recibos-chave-publica");
            if (codificada.length() > 128 || (evolucao != null && evolucao.length() > 128)) {
                throw new IllegalArgumentException();
            }
            var decoder = Base64.getDecoder();
            byte[] chaveRestauracao = decoder.decode(codificada);
            if (evolucao != null && java.util.Arrays.equals(chaveRestauracao, decoder.decode(evolucao))) {
                throw new IllegalArgumentException();
            }
            var chave = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(chaveRestauracao));
            return new ReciboRestauracaoAssinado(chave, despacho -> {
                ArquivoProtegido.verificarDiretorioLeitura(diretorio);
                return new ReciboRestauracaoAssinado.Recibo(
                        ArquivoProtegido.lerProtegido(diretorio.resolve(despacho + ".receipt"), 4096),
                        ArquivoProtegido.lerProtegido(diretorio.resolve(despacho + ".sig"), 64));
            });
        } catch (IOException | GeneralSecurityException | IllegalArgumentException falha) {
            throw new IllegalStateException("Configuracao de recibos de restauracao invalida.");
        }
    }
}
