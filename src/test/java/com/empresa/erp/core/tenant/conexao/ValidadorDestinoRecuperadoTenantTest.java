package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Plano;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.ConfirmacaoInstancia;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.Drenagem;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Alvo;

class ValidadorDestinoRecuperadoTenantTest {

    private static final long TENANT = 41L;
    private static final long LOCALIZACAO_ORIGEM = 51L;
    private static final long LOCALIZACAO_DESTINO = 52L;
    private static final long REVISAO = 17L;
    private static final UUID INSTANCIA = UUID.fromString("00000000-0000-0000-0000-000000000041");

    @Test
    void invalidaPoolDoTenantRestauradoSobDrenagemEContencaoConfirmadas() throws Exception {
        var catalogo = mock(LocalizacaoBancoTenantPlataformaRepository.class);
        var pools = mock(GerenciadorPoolsTenant.class);
        var schema = mock(ValidadorSchemaTenant.class);
        var destino = mock(DataSource.class);
        var conexao = mock(Connection.class);
        var consulta = mock(Statement.class);
        var linha = mock(ResultSet.class);
        var plano = plano();
        var alvo = alvo();

        when(catalogo.contarContencaoRecuperacao(TENANT, REVISAO, LOCALIZACAO_ORIGEM)).thenReturn(1L, 1L);
        when(destino.getConnection()).thenReturn(conexao);
        when(conexao.createStatement()).thenReturn(consulta);
        when(consulta.executeQuery("SELECT DATABASE(), @@server_uuid")).thenReturn(linha);
        when(linha.next()).thenReturn(true);
        when(linha.getString(1)).thenReturn(plano.destino().banco());
        when(linha.getString(2)).thenReturn(INSTANCIA.toString());

        var validador = new ValidadorDestinoRecuperadoTenant(schema);

        assertTrue(validador.compativelAposDrenagem(plano, alvo, drenagem(alvo), destino, catalogo, pools));

        verify(pools).suspenderTenantLocal(TENANT, REVISAO);
        verify(schema).validar(destino, plano.destino().banco(), plano.versaoFlyway());
    }

    @Test
    void naoInvalidaPoolsQuandoContencaoEstaAusente() {
        assertRecusaSemInvalidacao(0L);
    }

    @Test
    void naoInvalidaPoolsQuandoContencaoEstaAmbigua() {
        assertRecusaSemInvalidacao(2L);
    }

    private static void assertRecusaSemInvalidacao(long contencoes) {
        var catalogo = mock(LocalizacaoBancoTenantPlataformaRepository.class);
        var pools = mock(GerenciadorPoolsTenant.class);
        var schema = mock(ValidadorSchemaTenant.class);
        var alvo = alvo();
        when(catalogo.contarContencaoRecuperacao(TENANT, REVISAO, LOCALIZACAO_ORIGEM)).thenReturn(contencoes);

        var validador = new ValidadorDestinoRecuperadoTenant(schema);

        assertFalse(validador.compativelAposDrenagem(plano(), alvo, drenagem(alvo), mock(DataSource.class), catalogo,
                pools));

        verifyNoInteractions(pools);
        verify(schema, never()).validar(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString());
    }

    private static Plano plano() {
        var origem = new Identidade(TENANT, LOCALIZACAO_ORIGEM, INSTANCIA, "erp_origem_41");
        var destino = new Identidade(TENANT, LOCALIZACAO_DESTINO, INSTANCIA, "erp_recuperacao_41");
        return new Plano(origem, destino, "36");
    }

    private static Alvo alvo() {
        return new Alvo(71L, TENANT, LOCALIZACAO_ORIGEM, REVISAO, 18L, 4L, 9L, 3L);
    }

    private static Drenagem drenagem(Alvo alvo) {
        return new Drenagem(alvo, true, true, Set.of("backend-1"),
                List.of(new ConfirmacaoInstancia(alvo, "backend-1", true)));
    }
}
