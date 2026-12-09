package com.empresa.erp.core.security.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import org.springframework.context.annotation.Lazy;
import org.springframework.transaction.PlatformTransactionManager;

import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.service.AutenticacaoExternaService;
import com.empresa.erp.core.security.service.ValidadorCredencialExterna;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;

import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.service.ConsultaIdentidadeExternaService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;

/**
 * Registra a validação e a autenticação externa somente por importação explícita.
 */
@EnableConfigurationProperties(PoliticaIdentidadeExternaProperties.class)
public class ConfiguracaoIdentidadeExterna {

    @Bean
    ValidadorCredencialExterna validadorCredencialExterna(
            ContextoOrigemPersistencia contextoOrigem,
            ContextoTenant contextoTenant,
            PoliticaIdentidadeExternaProperties propriedades
    ) {
        return new ValidadorCredencialExterna(
                contextoOrigem, contextoTenant, propriedades.plataforma(), propriedades.tenants()
        );
    }

    /**
     * O serviço é criado apenas quando um consumidor solicita autenticação externa.
     */
    @Bean
    @Lazy
    AutenticacaoExternaService autenticacaoExternaService(
            ValidadorCredencialExterna validador,
            ContextoOrigemPersistencia contextoOrigem,
            ConsultaIdentidadeExternaService vinculos,
            UsuarioSessaoService sessoes,
            TokenSecurity tokenSecurity,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager plataforma,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager tenant
    ) {
        return new AutenticacaoExternaService(
                validador, contextoOrigem, vinculos, sessoes, tokenSecurity, plataforma, tenant
        );
    }
}
