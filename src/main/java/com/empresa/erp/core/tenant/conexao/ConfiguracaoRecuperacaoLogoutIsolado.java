package com.empresa.erp.core.tenant.conexao;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import com.empresa.erp.domain.acesso.usuarioSessao.service.ProdutorLogoutTenant;
import com.empresa.erp.domain.acesso.usuarioSessao.service.ProdutorLogoutTenant.LoteRecuperacao;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;

@ConditionalOnProperty(prefix = "app.tenant.logout-recuperacao", name = "habilitada", havingValue = "true")
public class ConfiguracaoRecuperacaoLogoutIsolado {
    private static final int TENANTS_POR_LOTE = 8;
    private static final int RECIBOS_POR_TENANT = 32;
    private static final Duration PRAZO = Duration.ofSeconds(15);

    @Bean
    @ConditionalOnProperty(prefix = "app.tenant.logout-recuperacao", name = "produtor-habilitado", havingValue = "true")
    ProdutorLogoutTenant produtorLogout(DiarioRevogacaoTenant diario, ProdutorLogoutTenant.Assinador assinador) {
        return new ProdutorLogoutTenant(diario, assinador);
    }

    @Bean
    RecuperacaoLogout recuperacaoLogout(Environment ambiente, DiarioRevogacaoTenant diario,
            ProdutorLogoutTenant.Assinador assinador, AdaptadorObservacaoProvisionamentoMySql adaptador,
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools) {
        if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                || !System.getProperty("os.name", "").startsWith("Windows")
                || !Boolean.TRUE.equals(ambiente.getProperty("app.tenant.isolado.execucao-autorizada", Boolean.class))) {
            throw new IllegalStateException("Recuperacao de logout nao autorizada neste ambiente.");
        }
        Path diretorio = Path.of(ambiente.getRequiredProperty("app.tenant.logout-recuperacao.credenciais-diretorio"));
        String host = ambiente.getRequiredProperty("app.tenant.logout-recuperacao.host-conta");
        if (!diretorio.isAbsolute() || !diretorio.equals(diretorio.normalize())
                || diretorio.startsWith(Path.of("").toAbsolutePath()) || !host.matches("[A-Za-z0-9_.:-]{1,255}")) {
            throw new IllegalStateException("Configuracao de recuperacao de logout invalida.");
        }
        for (String propriedade : List.of("app.tenant.credenciais-dpapi.diretorio",
                "app.tenant.provisionamento.observacao.credenciais-diretorio",
                "app.tenant.provisionamento.criacao.credenciais-diretorio",
                "app.tenant.provisionamento.migration.credenciais-diretorio",
                "app.tenant.provisionamento.admin.credenciais-diretorio",
                "app.tenant.provisionamento.convite.credenciais-diretorio",
                "app.tenant.provisionamento.fluxo-convite.credenciais-diretorio",
                "app.tenant.revogacao.credenciais-diretorio",
                "app.tenant.reativacao.credenciais-diretorio")) {
            String configurado = ambiente.getProperty(propriedade);
            if (configurado != null) {
                Path outro = Path.of(configurado).toAbsolutePath().normalize();
                if (outro.startsWith(diretorio) || diretorio.startsWith(outro)) {
                    throw new IllegalStateException("A leitura de recibos exige diretorio exclusivo.");
                }
            }
        }
        var fonte = new ResolvedorCredencialBancoTenantDpapi(diretorio, PRAZO, 1);
        var produtor = new ProdutorLogoutTenant(diario, assinador);
        return cursores -> {
            diario.autorizarRecuperacaoLogout();
            if (cursores == null || cursores.isEmpty() || cursores.size() > TENANTS_POR_LOTE
                    || cursores.entrySet().stream().anyMatch(e -> e.getKey() == null || e.getKey() <= 0
                        || e.getValue() == null || e.getValue() < 0)) {
                throw new IllegalArgumentException("Lote de recuperacao invalido.");
            }
            var pedidos = new java.util.TreeMap<>(cursores);
            long expira = System.nanoTime() + PRAZO.toNanos();
            Map<Long, Optional<LoteRecuperacao>> resultados = new LinkedHashMap<>();
            pedidos.forEach((tenant, cursor) -> {
                try {
                    resultados.put(tenant, adaptador.recuperarLogout(tenant, cursor, RECIBOS_POR_TENANT,
                            diario, produtor, fonte, politica.politica(), pools.parametrosPool(), host, expira));
                } catch (IllegalStateException falha) {
                    resultados.put(tenant, Optional.empty());
                }
            });
            return java.util.Collections.unmodifiableMap(resultados);
        };
    }

    public interface RecuperacaoLogout {
        /** Uma página por tenant. Resultado vazio preserva o cursor para nova tentativa. */
        Map<Long, Optional<LoteRecuperacao>> recuperar(Map<Long, Long> cursores);
    }
}
