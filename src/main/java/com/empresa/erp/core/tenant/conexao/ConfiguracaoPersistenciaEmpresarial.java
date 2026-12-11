package com.empresa.erp.core.tenant.conexao;


import org.springframework.context.annotation.Import;

import com.empresa.erp.core.persistencia.tenant.config.PersistenciaTenantConfig;

/**
 * Ponto de composição da persistência empresarial. A aplicação que importar
 * esta classe precisa fornecer o adaptador de credenciais do ambiente.
 */
@Import({ConfiguracaoGerenciadorPoolsTenant.class, PersistenciaTenantConfig.class})
public class ConfiguracaoPersistenciaEmpresarial {

}
