package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.core.tenant.conexao.ObservadorRestauracaoTenant.Observacao;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.*;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.*;

import tools.jackson.databind.json.JsonMapper;

class ObservadorRestauracaoTenantTest {
    private static final String CONTEUDO = "a".repeat(64);
    private final PosseManutencaoTenantRepository catalogo = mock(PosseManutencaoTenantRepository.class);
    private final Identidade destino = new Identidade(1, 2, UUID.randomUUID(), "erp_candidato");
    private final Chave chave = new Chave(1, 5, 8);
    private final UUID despacho = UUID.randomUUID();
    private final long prazo = System.nanoTime() + 10_000_000_000L;

    @Test
    void exigeConteudoIdentidadeEComprovacaoEstrutural() throws Exception {
        var backup = backup("v1", "v1");
        candidato(backup);
        assertTrue(observador(new Observacao(destino, true, CONTEUDO)).observar(chave, despacho, backup, prazo).isPresent());
        assertFalse(observador(new Observacao(destino, true, "b".repeat(64))).observar(chave, despacho, backup, prazo).isPresent());
        assertFalse(observador(new Observacao(destino, false, CONTEUDO)).observar(chave, despacho, backup, prazo).isPresent());
        var diferente = new Identidade(1, 2, UUID.randomUUID(), "erp_candidato");
        assertFalse(observador(new Observacao(diferente, true, CONTEUDO)).observar(chave, despacho, backup, prazo).isPresent());
    }

    @Test
    void recusaVersaoDiferenteDaAssinadaEPerdaDeContencao() throws Exception {
        assertTrue(verificarBackup("v1", "v2").isEmpty());
        var backup = backup("v1", "v1");
        var candidato = candidato(backup);
        when(catalogo.destinoObservacaoRestauracao(chave, despacho)).thenReturn(candidato).thenReturn(null);
        assertTrue(observador(new Observacao(destino, true, CONTEUDO)).observar(chave, despacho, backup, prazo).isEmpty());
    }

    ObservadorRestauracaoTenant.Evidencia evidencia() throws Exception {
        var backup = backup("v1", "v1");
        candidato(backup);
        return observador(new Observacao(destino, true, CONTEUDO)).observar(chave, despacho, backup, prazo).orElseThrow();
    }

    private ObservadorRestauracaoTenant observador(Observacao dado) {
        return new ObservadorRestauracaoTenant(catalogo, (alvo, limite) -> dado);
    }

    private DestinoObservacaoRestauracao candidato(ReferenciaVerificada backup) {
        byte[] requisicao = ReciboRestauracaoAssinado.requisicao(new PreparacaoRecuperacaoTenant.Artefato(null, backup));
        var intencao = new IntencaoObservada(chave, despacho, 1, 7, "RESTAURACAO",
                ReciboRestauracaoAssinado.sha256(requisicao), "c".repeat(64));
        var candidato = new DestinoObservacaoRestauracao(intencao, 2, 3, "localhost", 3307, "erp_candidato", 1, 1);
        when(catalogo.destinoObservacaoRestauracao(chave, despacho)).thenReturn(candidato);
        return candidato;
    }

    private ReferenciaVerificada backup(String assinada, String pedida) throws Exception {
        return verificarBackup(assinada, pedida).orElseThrow();
    }

    private java.util.Optional<ReferenciaVerificada> verificarBackup(String assinada, String pedida) throws Exception {
        var origem = new Identidade(1, 1, UUID.randomUUID(), "erp_origem");
        var plano = new Plano(origem, destino, "11");
        byte[] bytes = {1, 2, 3};
        byte[] manifesto = JsonMapper.builder().build().writeValueAsBytes(new Manifesto("dpt-backup-tenant-v1",
                origem, "11", true, bytes.length, ReciboRestauracaoAssinado.sha256(bytes), CONTEUDO, assinada));
        var chaves = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var assinatura = Signature.getInstance("Ed25519");
        assinatura.initSign(chaves.getPrivate());
        assinatura.update(manifesto);
        return new PreflightBackupTenant().verificarVersao(plano, new ObservacaoDestino(destino, true, true),
                chaves.getPublic(), manifesto, assinatura.sign(), pedida, (v, limite) -> new ByteArrayInputStream(bytes),
                bytes.length, prazo);
    }
}
