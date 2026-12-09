package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import com.empresa.erp.domain.plataforma.tenant.service.AcionadorManutencaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository;

@ConditionalOnProperty(prefix = "app.tenant.evolucao", name = "habilitada", havingValue = "true")
public class ConfiguracaoEvolucaoTenantIsolado {

    @Bean
    @ConditionalOnProperty(prefix = "app.tenant.evolucao", name = "drenagem-habilitada", havingValue = "true")
    com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.FonteDrenagem
            drenagemEvolucaoTenant(Environment ambiente, ReciboEvolucaoAssinado recibos) {
        try {
            Path diretorio = Path.of(ambiente.getRequiredProperty("app.tenant.evolucao.drenagem-diretorio"));
            if (!diretorio.isAbsolute() || !diretorio.equals(diretorio.normalize())
                    || diretorio.startsWith(Path.of("").toAbsolutePath())) {
                throw new IllegalArgumentException();
            }
            RegistroObservacaoProvisionamento.ArquivoProtegido.verificarDiretorioLeitura(diretorio);
            String publica = ambiente.getRequiredProperty("app.tenant.evolucao.drenagem-chave-publica");
            if (publica.length() > 128 || Arrays.equals(Base64.getDecoder().decode(publica),
                    Base64.getDecoder().decode(ambiente.getRequiredProperty("app.tenant.evolucao.recibos-chave-publica")))) {
                throw new IllegalArgumentException();
            }
            var chave = KeyFactory.getInstance("Ed25519").generatePublic(
                    new X509EncodedKeySpec(Base64.getDecoder().decode(publica)));
            return com.empresa.erp.domain.plataforma.tenant.service.EvidenciasEncerramentoAssinadas.drenagemEvolucao(alvo -> {
                try {
                    RegistroObservacaoProvisionamento.ArquivoProtegido.verificarDiretorioLeitura(diretorio);
                    String nome = alvo.operacao() + "-" + alvo.revisaoOperacao();
                    return new com.empresa.erp.domain.plataforma.tenant.service.EvidenciasEncerramentoAssinadas.Registro(
                            RegistroObservacaoProvisionamento.ArquivoProtegido.lerProtegido(diretorio.resolve(nome + ".json"), 256 * 1024),
                            RegistroObservacaoProvisionamento.ArquivoProtegido.lerProtegido(diretorio.resolve(nome + ".sig"), 64));
                } catch (IOException falha) {
                    return null;
                }
            }, chave, java.time.Clock.systemUTC());
        } catch (IOException | GeneralSecurityException | IllegalArgumentException falha) {
            throw new IllegalStateException("Configuracao da drenagem de evolucao invalida.");
        }
    }

    @Bean
    AcionadorManutencaoTenant acionadorManutencaoTenant(PosseManutencaoTenantRepository catalogo) {
        return new AcionadorManutencaoTenant(catalogo);
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.tenant.evolucao", name = "leitura-mysql-habilitada", havingValue = "true")
    ObservadorHistoricoEvolucaoTenant.FonteLeitura fonteLeituraEvolucaoMySql(
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools,
            @org.springframework.beans.factory.annotation.Qualifier("evolucaoResolvedorLeitura")
                    ResolvedorCredencialBancoTenantPort credenciais,
            FonteLeituraEvolucaoMySql.VinculosAutorizados vinculos) {
        return new FonteLeituraEvolucaoMySql(politica.politica(), pools.parametrosPool(), credenciais, vinculos);
    }

    @Bean
    ReciboEvolucaoAssinado reciboEvolucaoAssinado(Environment ambiente,
            org.springframework.beans.factory.ObjectProvider<ObservadorHistoricoEvolucaoTenant.FonteLeitura> fontes,
            PosseManutencaoTenantRepository catalogo,
            com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant validador) {
        if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                || !System.getProperty("os.name", "").startsWith("Windows")
                || !Boolean.TRUE.equals(ambiente.getProperty("app.tenant.isolado.execucao-autorizada", Boolean.class))) {
            throw new IllegalStateException("Evolucao de tenant nao autorizada neste ambiente.");
        }
        try {
            Path diretorio = Path.of(ambiente.getRequiredProperty("app.tenant.evolucao.recibos-diretorio"));
            if (!diretorio.isAbsolute() || !diretorio.equals(diretorio.normalize())
                    || diretorio.startsWith(Path.of("").toAbsolutePath())) {
                throw new IllegalArgumentException();
            }
            RegistroObservacaoProvisionamento.ArquivoProtegido.verificarDiretorioLeitura(diretorio);
            String codificada = ambiente.getRequiredProperty("app.tenant.evolucao.recibos-chave-publica");
            if (codificada.length() > 128) {
                throw new IllegalArgumentException();
            }
            var chave = KeyFactory.getInstance("Ed25519").generatePublic(
                    new X509EncodedKeySpec(Base64.getDecoder().decode(codificada)));
            var candidatas = fontes.stream().limit(2).toList();
            HistoricoSegregado observador = candidatas.size() == 1
                    ? new ObservadorHistoricoEvolucaoTenant(catalogo, validador, candidatas.get(0)) : null;
            return new ReciboEvolucaoAssinado(diretorio, chave,
                    observador == null ? null : observador::observar);
        } catch (IOException | GeneralSecurityException | IllegalArgumentException falha) {
            throw new IllegalStateException("Configuracao de recibos de evolucao invalida.");
        }
    }

    /** Fonte dedicada que resolve o destino autoritativo da intenção e observa o histórico efetivo com leitura segregada. */
    @FunctionalInterface
    public interface HistoricoSegregado {
        String observar(PosseManutencaoTenantRepository.IntencaoObservada intencao);
    }
}
