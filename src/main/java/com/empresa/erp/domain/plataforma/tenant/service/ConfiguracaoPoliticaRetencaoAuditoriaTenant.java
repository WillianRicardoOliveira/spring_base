package com.empresa.erp.domain.plataforma.tenant.service;

import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Trilha;
import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.CategoriaRegistro;
import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.Classe;
import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.Meio;
import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.PrazoAprovado;

/** Carrega apenas políticas explicitamente fornecidas pela configuração externa. */
@Configuration(proxyBeanMethods = false)
public class ConfiguracaoPoliticaRetencaoAuditoriaTenant {
    private static final String PREFIXO = "app.tenant.auditoria.retencao.politicas.";

    @Bean
    Map<Classe, PrazoAprovado> politicasRetencaoAuditoriaTenant(Environment ambiente) {
        Map<Classe, PrazoAprovado> politicas = new HashMap<>();
        for (Trilha trilha : Trilha.values()) {
            for (Meio meio : Meio.values()) {
                for (CategoriaRegistro categoria : CategoriaRegistro.values()) {
                    Classe classe;
                    try {
                        classe = new Classe(trilha, meio, categoria);
                    } catch (IllegalArgumentException categoriaIncompativel) {
                        continue;
                    }
                    String base = PREFIXO + nome(trilha) + "." + nome(meio) + "." + nome(categoria) + ".";
                    String chaveDuracao = base + "duracao";
                    String chaveMarco = base + "marco-alternativo";
                    boolean duracaoConfigurada = ambiente.containsProperty(chaveDuracao);
                    boolean marcoConfigurado = ambiente.containsProperty(chaveMarco);
                    if (!duracaoConfigurada && !marcoConfigurado) {
                        continue;
                    }
                    if (!duracaoConfigurada || !marcoConfigurado) {
                        throw new IllegalStateException("Configuracao de retencao incompleta para " + base);
                    }
                    Duration duracao;
                    try {
                        duracao = Duration.parse(ambiente.getRequiredProperty(chaveDuracao));
                    } catch (RuntimeException invalida) {
                        throw new IllegalStateException("Duracao de retencao invalida para " + base, invalida);
                    }
                    boolean marcoAlternativo;
                    try {
                        marcoAlternativo = ambiente.getRequiredProperty(chaveMarco, Boolean.class);
                    } catch (RuntimeException invalido) {
                        throw new IllegalStateException("Marco de retencao invalido para " + base, invalido);
                    }
                    try {
                        politicas.put(classe, new PrazoAprovado(duracao, marcoAlternativo));
                    } catch (RuntimeException invalida) {
                        throw new IllegalStateException("Prazo de retencao invalido para " + base, invalida);
                    }
                }
            }
        }
        return Map.copyOf(politicas);
    }

    private static String nome(Enum<?> valor) {
        return valor.name().toLowerCase(Locale.ROOT);
    }
}
