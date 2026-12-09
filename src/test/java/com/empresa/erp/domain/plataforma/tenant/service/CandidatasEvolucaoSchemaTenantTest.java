package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

class CandidatasEvolucaoSchemaTenantTest {

    private final EntityManager central = mock(EntityManager.class);
    private final CandidatasEvolucaoSchemaTenant consulta = new CandidatasEvolucaoSchemaTenant();

    CandidatasEvolucaoSchemaTenantTest() {
        ReflectionTestUtils.setField(consulta, "central", central);
    }

    @Test
    void rejeitaDestinoEquivalenteRegressaoELimiteInvalidoAntesDeConsultar() {
        assertThrows(IllegalArgumentException.class, () -> consulta.buscar("0011", "11", 0, 8));
        assertThrows(IllegalArgumentException.class, () -> consulta.buscar("11", "2", 0, 8));
        assertThrows(IllegalArgumentException.class, () -> consulta.buscar("10", "11", 0, 65));
        verifyNoInteractions(central);
    }

    @Test
    void paginaPorTenantELimitaAConsultaCentral() {
        var sql = mock(Query.class, org.mockito.Mockito.RETURNS_SELF);
        when(central.createNativeQuery(anyString())).thenAnswer(chamada -> {
            String texto = chamada.getArgument(0);
            org.junit.jupiter.api.Assertions.assertTrue(texto.contains("ORDER BY t.id"));
            org.junit.jupiter.api.Assertions.assertTrue(texto.contains("r.confirmado_em IS NOT NULL"));
            return sql;
        });
        when(sql.getResultList()).thenReturn(List.<Object[]>of(new Object[]{7, 9, 3, 4, 5, 6, "10", 8}));

        var candidatas = consulta.buscar("10", "11", 6, 8);

        org.mockito.Mockito.verify(sql).setParameter("apos", 6L);
        org.mockito.Mockito.verify(sql).setMaxResults(8);
        assertEquals(new CandidatasEvolucaoSchemaTenant.Candidata(7, 9, 3, 4, 5, 6, "10", "11", 8),
                candidatas.get(0));
    }
}
