package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.ConfirmacaoInstancia;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.Drenagem;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.Inventario;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.Propriedade;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Alvo;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Recurso;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Situacao;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Tipo;

class ConfiguracaoEvidenciaEncerramentoTenantTest {

    private static final Alvo ALVO = new Alvo(1, 2, 3, 4, 5, 6, 7, 8);
    private final ConfiguracaoEvidenciaEncerramentoTenant configuracao = new ConfiguracaoEvidenciaEncerramentoTenant();
    private final Recurso recurso = new Recurso(Tipo.CREDENCIAL, "fixture-runtime", Situacao.RETIRADO, "a".repeat(64));

    @Test
    void inventarioVazioOuRecursoDeOutroTenantNaoSaoEvidencia() {
        for (List<Propriedade> recursos : List.of(List.<Propriedade>of(),
                List.of(new Propriedade(9, ALVO.localizacao(), false, recurso)))) {
            var porta = configuracao.evidenciaEncerramentoTenant(
                    alvo -> new Inventario(alvo, true, recursos),
                    alvo -> { throw new AssertionError("Drenagem nao deve ser consultada."); });
            assertNull(porta.verificar(ALVO));
        }
    }

    @Test
    void instanciaAusenteOuDeRevisaoAnteriorImpedeDrenagem() {
        var anterior = new Alvo(1, 2, 3, 4, 4, 6, 7, 8);
        var a = new ConfirmacaoInstancia(ALVO, "fixture-a", true);
        var bObsoleta = new ConfirmacaoInstancia(anterior, "fixture-b", true);
        var bVigente = new ConfirmacaoInstancia(ALVO, "fixture-b", true);

        assertFalse(verificarDrenagem(List.of(a)));
        assertFalse(verificarDrenagem(List.of(a, bObsoleta)));
        assertTrue(verificarDrenagem(List.of(a, bVigente)));
    }

    private boolean verificarDrenagem(List<ConfirmacaoInstancia> confirmacoes) {
        return configuracao.evidenciaEncerramentoTenant(
                alvo -> new Inventario(alvo, true, List.of(new Propriedade(2, 3, false, recurso))),
                alvo -> new Drenagem(alvo, true, true, Set.of("fixture-a", "fixture-b"), confirmacoes))
                .verificar(ALVO).drenagemConfirmada();
    }
}
