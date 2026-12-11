package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.empresa.erp.core.tenant.conexao.AdaptadorMySqlShellTenant.Acesso;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Chave;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoRestauracao;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada;

class FontesMySqlShellTenantTest {
    private static final Identidade ORIGEM = new Identidade(3, 8,
            UUID.fromString("12345678-1234-1234-1234-123456789012"), "erp_tenant_3");
    private static final Acesso ACESSO = new Acesso(ORIGEM, "mysql.backup.internal", 3306,
            "dpt_backup", "dpt_backup@%", () -> "senha-fixture".toCharArray(), false, null);

    @Test
    void modoSomenteBackupResolveOrigemSemConsultarFontesDeCandidatoOuRestauracao() throws Exception {
        var chamadasOrigem = new AtomicInteger();
        var fontes = new FontesMySqlShellTenant((identidade, prazo) -> {
            chamadasOrigem.incrementAndGet();
            return ACESSO;
        });

        assertSame(ACESSO, fontes.exportacao(ORIGEM, prazo()));
        assertNull(fontes.verificacao(destinoObservado(), prazo()));
        assertNull(fontes.resolver(UUID.randomUUID(), ORIGEM, null));
        assertEquals(1, chamadasOrigem.get());
    }

    @Test
    void modoSomenteBackupRecusaAcessoDeOrigemComIdentidadeDivergente() throws Exception {
        var divergente = new Identidade(4, 9,
                UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"), "erp_tenant_4");
        var acessoDivergente = new Acesso(divergente, "mysql.backup.internal", 3306,
                "dpt_backup", "dpt_backup@%", () -> "senha-fixture".toCharArray(), false, null);
        var fontes = new FontesMySqlShellTenant((identidade, prazo) -> acessoDivergente);

        assertNull(fontes.exportacao(ORIGEM, prazo()));
    }

    private static DestinoObservacaoRestauracao destinoObservado() {
        return new DestinoObservacaoRestauracao(
                new IntencaoObservada(new Chave(ORIGEM.tenant(), 12, 4), UUID.randomUUID(),
                        2, 7, "RESTAURACAO", "a".repeat(64), "b".repeat(64)),
                19, 2, "mysql.candidato.internal", 3306, "erp_candidato_3", 5, 6);
    }

    private static long prazo() {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    }
}
