package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.AdmissaoExportacaoTenant.Aprovacao;
import com.empresa.erp.domain.plataforma.tenant.service.AdmissaoExportacaoTenant.Pedido;
import com.empresa.erp.domain.plataforma.tenant.service.AdmissaoExportacaoTenant.PoliticaComprovada;

class AdmissaoExportacaoTenantTest {

    @Test
    void aprovacaoNaoPodeMudarRevisaoDestinoOuAcumularPapeis() {
        var id = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var destinatario = UUID.fromString("00000000-0000-0000-0000-000000000002");
        var destino = UUID.fromString("00000000-0000-0000-0000-000000000003");
        var escopo = Set.of("FIXTURE");
        var pedido = new Pedido(id, 4, 5, 1, escopo, destinatario, destino);
        var politica = new PoliticaComprovada(4, 5, 6, escopo, destinatario, destino, true, true, true, true);

        assertTrue(AdmissaoExportacaoTenant.podeAdmitir(pedido, new Aprovacao(6, pedido), politica));
        assertFalse(AdmissaoExportacaoTenant.podeAdmitir(pedido, new Aprovacao(5, pedido), politica));
        assertFalse(AdmissaoExportacaoTenant.podeAdmitir(pedido,
                new Aprovacao(6, new Pedido(id, 4, 5, 2, escopo, destinatario, destino)), politica));
        assertFalse(AdmissaoExportacaoTenant.podeAdmitir(pedido, new Aprovacao(6, pedido),
                new PoliticaComprovada(4, 5, 6, escopo, destinatario, id, true, true, true, true)));
    }
}
