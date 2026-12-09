package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.*;

class LeituraConteudoRestauradoMySqlTest {
    @Test
    void recusaContaDeOutroTenantAntesDeAbrirConexao() {
        var fonte = mock(DataSource.class);
        var identidade = new Identidade(2, 3, UUID.randomUUID(), "erp_candidato");
        var perfil = new CompromissoConteudoMySql.Perfil("piloto_v1",
                List.of(new CompromissoConteudoMySql.Tabela("produto", List.of("id"), List.of("id"))));
        var intencao = new IntencaoObservada(new Chave(1, 1, 1), UUID.randomUUID(), 1, 1,
                "RESTAURACAO", "a".repeat(64), "b".repeat(64));
        var alvo = new DestinoObservacaoRestauracao(intencao, 3, 1, "laboratorio", 3306, "erp_candidato", 1, 1);
        var leitor = new LeituraConteudoRestauradoMySql(perfil,
                c -> new LeituraConteudoRestauradoMySql.Acesso(identidade, "leitor@localhost", fonte));

        assertNull(leitor.observar(alvo, System.nanoTime() + 1_000_000_000));
        verifyNoInteractions(fonte);
    }
}
