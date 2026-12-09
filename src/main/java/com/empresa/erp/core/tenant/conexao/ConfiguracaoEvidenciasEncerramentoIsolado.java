package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.util.Arrays;
import java.util.Base64;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Alvo;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciasEncerramentoAssinadas;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciasEncerramentoAssinadas.Registro;

/** Composição opt-in para evidências externas, assinadas e publicadas pelo operador isolado. */
@ConditionalOnProperty(prefix = "app.tenant.encerramento.evidencias", name = "habilitadas", havingValue = "true")
@Import(ConfiguracaoEvidenciaEncerramentoTenant.class)
public class ConfiguracaoEvidenciasEncerramentoIsolado {

    private static final String PREFIXO = "app.tenant.encerramento.evidencias.";

    @Bean
    EvidenciasEncerramentoAssinadas evidenciasEncerramentoAssinadas(Environment ambiente) {
        if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                || !System.getProperty("os.name", "").startsWith("Windows")
                || !Boolean.TRUE.equals(ambiente.getProperty("app.tenant.isolado.execucao-autorizada", Boolean.class))) {
            throw new IllegalStateException("Evidencias de encerramento nao autorizadas para o ambiente.");
        }
        Path inventario = diretorio(ambiente, "inventario-diretorio");
        Path drenagem = diretorio(ambiente, "drenagem-diretorio");
        if (inventario.startsWith(drenagem) || drenagem.startsWith(inventario)) {
            throw new IllegalStateException("Os registros de inventario e drenagem exigem diretorios separados.");
        }
        return new EvidenciasEncerramentoAssinadas(alvo -> ler(inventario, alvo), chave(ambiente, "inventario-chave-publica"),
                alvo -> ler(drenagem, alvo), chave(ambiente, "drenagem-chave-publica"), Clock.systemUTC());
    }

    private static Path diretorio(Environment ambiente, String nome) {
        Path caminho = Path.of(ambiente.getRequiredProperty(PREFIXO + nome));
        if (!caminho.isAbsolute() || !caminho.equals(caminho.normalize()) || !Path.of("C:/").equals(caminho.getRoot())
                || caminho.startsWith(Path.of("").toAbsolutePath())) {
            throw new IllegalStateException("Diretorio de evidencias invalido.");
        }
        return caminho;
    }

    private static PublicKey chave(Environment ambiente, String nome) {
        try {
            String codificada = ambiente.getRequiredProperty(PREFIXO + nome);
            if (codificada.length() > 128) {
                throw new IllegalArgumentException();
            }
            return KeyFactory.getInstance("Ed25519").generatePublic(
                    new X509EncodedKeySpec(Base64.getDecoder().decode(codificada)));
        } catch (IllegalArgumentException | GeneralSecurityException falha) {
            throw new IllegalStateException("Chave publica de evidencia invalida.");
        }
    }

    private static Registro ler(Path diretorio, Alvo alvo) {
        try {
            RegistroObservacaoProvisionamento.ArquivoProtegido.verificarDiretorioLeitura(diretorio);
            String nome = alvo.operacao() + "-" + alvo.revisaoOperacao();
            return new Registro(
                    RegistroObservacaoProvisionamento.ArquivoProtegido.lerProtegido(diretorio.resolve(nome + ".json"), 256 * 1024),
                    RegistroObservacaoProvisionamento.ArquivoProtegido.lerProtegido(diretorio.resolve(nome + ".sig"), 64));
        } catch (IOException falha) {
            return null;
        }
    }
}
