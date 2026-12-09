package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;

class DiarioRevogacaoTenantTest {

    @Test
    void fonteAusenteNaoAbreTransacaoNemConfirmaRecibo() {
        var gerenciador = mock(PlatformTransactionManager.class);
        var diario = new DiarioRevogacaoTenant(new ObjectProvider<>() {
            @Override
            public DiarioRevogacaoTenant.Autenticador getIfAvailable() {
                return null;
            }
        }, gerenciador);
        var evento = new DiarioRevogacaoTenant.Evento(1, UUID_FIXO,
                DiarioRevogacaoTenant.Tipo.CREDENCIAL_USUARIO, 2, null, null,
                DiarioRevogacaoTenant.Origem.EMPRESARIAL, null, 3L, null, 4, "a".repeat(64));

        assertTrue(diario.registrar(evento, new byte[]{1}).isEmpty());
        assertFalse(diario.confirmar(evento, "b".repeat(64), new byte[]{1}));
        verifyNoInteractions(gerenciador);
    }

    private static final UUID UUID_FIXO = UUID.fromString("00000000-0000-0000-0000-000000000001");
}
