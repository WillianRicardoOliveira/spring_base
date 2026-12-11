package com.empresa.erp;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.empresa.erp.core.tenant.conexao.AdaptadorObservacaoProvisionamentoMySql;
import com.empresa.erp.core.tenant.conexao.ConfiguracaoCredenciaisTenantGerenciadas;
import com.empresa.erp.core.tenant.conexao.ConfiguracaoPersistenciaEmpresarial;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.ConfiguracaoAcionamentoProvisionamentoTenant;

@EnableScheduling
@Import({ConfiguracaoPersistenciaEmpresarial.class, ConfiguracaoCredenciaisTenantGerenciadas.class,
        AdaptadorObservacaoProvisionamentoMySql.Configuracao.class,
        ConfiguracaoAcionamentoProvisionamentoTenant.class})
@SpringBootApplication
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}