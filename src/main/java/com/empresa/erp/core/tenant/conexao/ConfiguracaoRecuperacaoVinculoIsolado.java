package com.empresa.erp.core.tenant.conexao;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import com.empresa.erp.domain.usuario.service.RevogacaoVinculoOrganizacionalService.LeituraAutorizada;

public class ConfiguracaoRecuperacaoVinculoIsolado {
    private static final String PREFIXO = "app.tenant.diario.vinculos-recuperacao.";
    private static final String PREFIXO_PERFIS = "app.tenant.diario.perfis-recuperacao.";
    private static final String PREFIXO_CREDENCIAIS = "app.tenant.diario.credenciais-recuperacao.";

    @Bean
    @ConditionalOnProperty(prefix = "app.tenant.diario.vinculos-recuperacao", name = "habilitada", havingValue = "true")
    LeituraAutorizada leituraAutorizadaVinculo(Environment ambiente, AdaptadorObservacaoProvisionamentoMySql adaptador,
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools) {
        Fonte configuracao = configurarFonte(ambiente, PREFIXO, "app.tenant.diario.vinculos-habilitados");
        var fonte = configuracao.resolvedor();
        var host = configuracao.host();
        var prazo = configuracao.prazo();
        return new LeituraAutorizada() {
            @Override
            public java.util.Optional<String> ler(
                    com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento evento) {
                return adaptador.lerReciboVinculo(evento, fonte, politica.politica(), pools.parametrosPool(), host,
                        System.nanoTime() + prazo.toNanos());
            }

            @Override
            public java.util.Optional<String> lerMarcador(
                    com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento evento,
                    com.empresa.erp.domain.plataforma.tenant.service.EncerramentoSemEfeitoVinculo.Destino destino) {
                return adaptador.lerMarcadorVinculo(evento, destino, fonte, politica.politica(), pools.parametrosPool(),
                        host, System.nanoTime() + prazo.toNanos());
            }
        };
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.tenant.diario.perfis-recuperacao", name = "habilitada", havingValue = "true")
    com.empresa.erp.domain.acesso.perfil.service.RevogacaoPerfisTenantService.LeituraAutorizada leituraAutorizadaPerfis(
            Environment ambiente, AdaptadorObservacaoProvisionamentoMySql adaptador,
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools) {
        Fonte fonte = configurarFonte(ambiente, PREFIXO_PERFIS, "app.tenant.diario.perfis-habilitados");
        return evento -> adaptador.lerReciboPerfil(evento, fonte.resolvedor(), politica.politica(),
                pools.parametrosPool(), fonte.host(), System.nanoTime() + fonte.prazo().toNanos());
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.tenant.diario", name = "credenciais-recuperacao-habilitada", havingValue = "true")
    com.empresa.erp.domain.usuario.service.RecuperacaoAlteracaoCredencialTenant.LeituraAutorizada leituraAutorizadaCredenciais(
            Environment ambiente, AdaptadorObservacaoProvisionamentoMySql adaptador,
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools) {
        Fonte fonte = configurarFonte(ambiente, PREFIXO_CREDENCIAIS, "app.tenant.diario.credenciais-recuperacao-habilitada");
        return evento -> adaptador.lerReciboCredencial(evento, fonte.resolvedor(), politica.politica(),
                pools.parametrosPool(), fonte.host(), System.nanoTime() + fonte.prazo().toNanos());
    }

    private static Fonte configurarFonte(Environment ambiente, String prefixo, String chaveProdutor) {
        if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                || !System.getProperty("os.name", "").startsWith("Windows")
                || !Boolean.TRUE.equals(ambiente.getProperty("app.tenant.isolado.execucao-autorizada", Boolean.class))
                || !Boolean.TRUE.equals(ambiente.getProperty(chaveProdutor, Boolean.class))) {
            throw new IllegalStateException("Recuperacao de vinculo nao autorizada neste ambiente.");
        }
        Path diretorio = Path.of(ambiente.getRequiredProperty(prefixo + "credenciais-diretorio"));
        String host = ambiente.getRequiredProperty(prefixo + "host-conta");
        if (!diretorio.isAbsolute() || !diretorio.equals(diretorio.normalize())
                || diretorio.startsWith(Path.of("").toAbsolutePath()) || !host.matches("[A-Za-z0-9_.:-]{1,255}")) {
            throw new IllegalStateException("Configuracao de leitura de comprovantes invalida.");
        }
        for (String propriedade : List.of("app.tenant.credenciais-dpapi.diretorio",
                "app.tenant.provisionamento.observacao.credenciais-diretorio",
                "app.tenant.provisionamento.criacao.credenciais-diretorio",
                "app.tenant.provisionamento.migration.credenciais-diretorio",
                "app.tenant.provisionamento.admin.credenciais-diretorio",
                "app.tenant.provisionamento.convite.credenciais-diretorio",
                "app.tenant.provisionamento.fluxo-convite.credenciais-diretorio",
                "app.tenant.logout-recuperacao.credenciais-diretorio",
                "app.tenant.revogacao.credenciais-diretorio",
                "app.tenant.reativacao.credenciais-diretorio", PREFIXO + "credenciais-diretorio",
                PREFIXO_PERFIS + "credenciais-diretorio", PREFIXO_CREDENCIAIS + "credenciais-diretorio")) {
            if (propriedade.equals(prefixo + "credenciais-diretorio")) {
                continue;
            }
            String configurado = ambiente.getProperty(propriedade);
            if (configurado != null) {
                Path outro = Path.of(configurado).toAbsolutePath().normalize();
                if (outro.startsWith(diretorio) || diretorio.startsWith(outro)) {
                    throw new IllegalStateException("A leitura de comprovantes exige diretorio exclusivo.");
                }
            }
        }
        var prazo = Duration.ofSeconds(15);
        return new Fonte(new ResolvedorCredencialBancoTenantDpapi(diretorio, prazo, 1), host, prazo);
    }

    private record Fonte(ResolvedorCredencialBancoTenantDpapi resolvedor, String host, Duration prazo) {
    }
}
