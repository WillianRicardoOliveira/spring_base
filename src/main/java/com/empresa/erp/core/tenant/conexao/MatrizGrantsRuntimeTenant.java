package com.empresa.erp.core.tenant.conexao;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Matriz para a operação empresarial após o onboarding. Inclui concessões por coluna quando necessárias. */
final class MatrizGrantsRuntimeTenant {
    static Map<String, Set<String>> grants(boolean diarioVinculos, boolean diarioSessoes, boolean resetSenha) {
        return construir(diarioVinculos, diarioSessoes, resetSenha);
    }

    private MatrizGrantsRuntimeTenant() {
    }

    private static Map<String, Set<String>> construir(boolean diarioVinculos, boolean diarioSessoes, boolean resetSenha) {
        Map<String, Set<String>> mapa = new HashMap<>();
        for (String tabela : CredenciaisProvisionamentoMySql.TABELAS_RUNTIME_PRE_CONVITE) {
            mapa.put(tabela, Set.of("SELECT"));
        }
        for (String tabela : Set.of("usuario", "usuario_organizacao", "perfil", "perfil_permissao",
                "usuario_perfil", "usuario_empresa", "usuario_estabelecimento", "usuario_sessao",
                "usuario_login_tentativa", "empresa", "estabelecimento", "unidade_medida", "marca",
                "produto", "produto_sequencia")) {
            mapa.put(tabela, Set.of("SELECT", "INSERT", "UPDATE"));
        }
        mapa.put("usuario_identidade_externa", Set.of("SELECT", "UPDATE"));
        mapa.put("usuario_login_tentativa_reserva", Set.of("SELECT", "INSERT", "DELETE"));
        if (diarioVinculos || resetSenha) {
            mapa.put("tenant_recibo_alteracao_seguranca", Set.of("SELECT", "INSERT"));
        }
        if (diarioSessoes) {
            mapa.put("tenant_recibo_revogacao_sessao", Set.of("SELECT", "INSERT"));
        }
        if (resetSenha) {
            mapa.put("usuario_recuperacao_credencial", Set.of("SELECT", "INSERT", "UPDATE (consumido_em)"));
        }
        return Map.copyOf(mapa);
    }
}
