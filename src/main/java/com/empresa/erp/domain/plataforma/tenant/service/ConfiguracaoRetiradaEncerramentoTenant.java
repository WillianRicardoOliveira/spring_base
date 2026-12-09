package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.context.annotation.Bean;

/** Importação explícita após instalar os dois adaptadores autorizados de retirada. */
public class ConfiguracaoRetiradaEncerramentoTenant {

    @Bean
    ExecutorRetiradaEncerramentoTenant executorRetiradaEncerramentoTenant(
            RegistroRetiradaEncerramentoTenant registro, ExecutorRetiradaEncerramentoTenant.RetiradaIntegracao integracoes,
            ExecutorRetiradaEncerramentoTenant.RevogacaoAutorizacaoOperacional credenciais) {
        return new ExecutorRetiradaEncerramentoTenant(registro, integracoes, credenciais);
    }
}
