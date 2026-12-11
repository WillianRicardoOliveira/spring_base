package com.empresa.erp.core.tenant.conexao;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;


@TestConfiguration(proxyBeanMethods = false)
@Profile("dev")
@ConditionalOnProperty(name = "app.tenant.adocao-dev.observacao-assinada", havingValue = "true")
@ConditionalOnBean(com.empresa.erp.ApplicationDptDesenvolvimento.class)
@Import(ConfiguracaoObservacaoDesenvolvimento.class)
public class FonteAssinadaAdocaoDev {
    @Bean
    @ConditionalOnProperty(name = "app.tenant.provisionamento.observacao.fonte", havingValue = "MEMORIA")
    MemoriaAdocaoDev memoriaAdocaoDev(Environment ambiente) {
        ConfiguracaoObservacaoDesenvolvimento.validarEscopoAdocao(ambiente);
        return new MemoriaAdocaoDev(ambiente.getRequiredProperty(
                "app.tenant.provisionamento.observacao.chave-publica-ed25519"));
    }
    @Bean
    @org.springframework.context.annotation.Primary
    @ConditionalOnProperty(name = "app.tenant.provisionamento.observacao.fonte", havingValue = "MEMORIA")
    MemoriaRuntimeAdocaoDev memoriaRuntimeAdocaoDev(Environment ambiente) {
        ConfiguracaoObservacaoDesenvolvimento.validarEscopoAdocao(ambiente);
        return new MemoriaRuntimeAdocaoDev();
    }
}

