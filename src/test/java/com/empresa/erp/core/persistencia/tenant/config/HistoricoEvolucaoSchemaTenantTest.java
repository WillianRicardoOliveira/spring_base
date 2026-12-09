package com.empresa.erp.core.persistencia.tenant.config;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;

class HistoricoEvolucaoSchemaTenantTest {

    @Test
    void aceitaApenasPendenciasAprovadasSobreHistoricoAplicadoExato() {
        var aplicada = migracao("10", MigrationState.SUCCESS);
        var pendente = migracao("11", MigrationState.PENDING);
        assertTrue(evoluivel(aplicada, aplicada, pendente));

        assertFalse(evoluivel(migracao("9", MigrationState.SUCCESS), aplicada, pendente));
        assertFalse(evoluivel(aplicada, aplicada, migracao("11", MigrationState.FAILED)));
        assertFalse(evoluivel(aplicada, aplicada, pendente, migracao("12", MigrationState.PENDING)));
        assertFalse(evoluivel(aplicada, aplicada, migracao("9", MigrationState.PENDING), pendente));
        assertFalse(evoluivel(aplicada, aplicada));
    }

    @Test
    void digestUsaOrdemInstaladaIdentidadeDoScriptEChecksum() {
        var anterior = instalada("10", 1, 15);
        var atual = instalada("11", 2, 25);
        var destino = MigrationVersion.fromVersion("11");
        var esperado = ValidadorSchemaTenant.digestHistorico(new MigrationInfo[]{anterior, atual}, destino);
        org.junit.jupiter.api.Assertions.assertEquals(esperado,
                ValidadorSchemaTenant.digestHistorico(new MigrationInfo[]{atual, anterior}, destino));
        org.junit.jupiter.api.Assertions.assertNotEquals(esperado,
                ValidadorSchemaTenant.digestHistorico(new MigrationInfo[]{anterior, instalada("11", 2, 26)}, destino));
        org.junit.jupiter.api.Assertions.assertThrows(com.empresa.erp.core.exception.ValidacaoException.class,
                () -> ValidadorSchemaTenant.digestHistorico(new MigrationInfo[]{anterior, instalada("11", 3, 25)}, destino));
        org.junit.jupiter.api.Assertions.assertThrows(com.empresa.erp.core.exception.ValidacaoException.class,
                () -> ValidadorSchemaTenant.digestHistorico(new MigrationInfo[]{atual, instalada("12", 1, 25)}, destino));
    }

    @Test
    void historicoDeOutraTrilhaEHistoricoIncompletoSaoIncompativeis() {
        var destino = MigrationVersion.fromVersion("11");
        var outraTrilha = instalada("11", 1, 10);
        when(outraTrilha.getScript()).thenReturn("../migration-platform/V0011__base.sql");
        org.junit.jupiter.api.Assertions.assertThrows(com.empresa.erp.core.exception.ValidacaoException.class,
                () -> ValidadorSchemaTenant.digestHistorico(new MigrationInfo[]{outraTrilha}, destino));
        org.junit.jupiter.api.Assertions.assertThrows(com.empresa.erp.core.exception.ValidacaoException.class,
                () -> ValidadorSchemaTenant.digestHistorico(new MigrationInfo[]{}, destino));
    }

    private static MigrationInfo instalada(String versao, int ordem, int checksum) {
        var migracao = migracao(versao, MigrationState.SUCCESS);
        when(migracao.getInstalledRank()).thenReturn(ordem);
        when(migracao.getChecksum()).thenReturn(checksum);
        when(migracao.getScript()).thenReturn("V" + versao + "__teste.sql");
        return migracao;
    }

    private static boolean evoluivel(MigrationInfo atual, MigrationInfo... linhas) {
        var historico = mock(MigrationInfoService.class);
        when(historico.current()).thenReturn(atual);
        when(historico.all()).thenReturn(linhas);
        return ValidadorSchemaTenant.historicoEvoluivel(historico,
                MigrationVersion.fromVersion("10"), MigrationVersion.fromVersion("11"));
    }

    private static MigrationInfo migracao(String versao, MigrationState estado) {
        var info = mock(MigrationInfo.class);
        when(info.isVersioned()).thenReturn(true);
        when(info.getVersion()).thenReturn(MigrationVersion.fromVersion(versao));
        when(info.getState()).thenReturn(estado);
        return info;
    }
}
