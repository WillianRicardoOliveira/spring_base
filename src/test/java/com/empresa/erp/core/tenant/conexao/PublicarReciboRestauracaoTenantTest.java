package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.Signature;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PublicarReciboRestauracaoTenantTest {
    @TempDir
    Path diretorio;

    @Test
    void publicaAssinaturaValidaERepeteSemSubstituir() throws Exception {
        var evidencia = evidenciaComPerfil();
        var chaves = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var observador = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var publicador = new PublicarReciboRestauracaoTenant(diretorio.toRealPath(), chaves.getPrivate(), observador.getPublic());
        assertFalse(publicador.publicar(null, null));
        assertFalse(publicador.publicar(evidencia, evidencia.autenticar(chaves.getPrivate())));
        assertTrue(publicador.publicar(evidencia, evidencia.autenticar(observador.getPrivate())));
        assertTrue(publicador.publicar(evidencia, evidencia.autenticar(observador.getPrivate())));

        byte[] dados = Files.readAllBytes(diretorio.resolve(evidencia.despacho() + ".receipt"));
        assertArrayEquals(evidencia.dados(), dados);
        var verificador = Signature.getInstance("Ed25519");
        verificador.initVerify(chaves.getPublic());
        verificador.update(dados);
        assertTrue(verificador.verify(Files.readAllBytes(diretorio.resolve(evidencia.despacho() + ".sig"))));
    }

    private ObservadorRestauracaoTenant.Evidencia evidenciaComPerfil() throws Exception {
        var origem = new PreflightBackupTenant.Identidade(1, 1, java.util.UUID.randomUUID(), "erp_origem");
        var destino = new PreflightBackupTenant.Identidade(1, 2, java.util.UUID.randomUUID(), "erp_candidato");
        var plano = new PreflightBackupTenant.Plano(origem, destino, "11");
        var chave = new com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Chave(1, 5, 8);
        var despacho = java.util.UUID.randomUUID();
        long prazo = System.nanoTime() + 10_000_000_000L;
        byte[] bytes = {1, 2, 3};
        String conteudo = "a".repeat(64);
        String perfil = "piloto_v1";
        byte[] manifesto = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsBytes(
                new PreflightBackupTenant.Manifesto("dpt-backup-tenant-v1", origem, "11", true, bytes.length,
                        ReciboRestauracaoAssinado.sha256(bytes), conteudo, "v1", perfil));
        var chaves = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var assinatura = Signature.getInstance("Ed25519");
        assinatura.initSign(chaves.getPrivate());
        assinatura.update(manifesto);
        var backup = new PreflightBackupTenant().verificarVersao(plano,
                new PreflightBackupTenant.ObservacaoDestino(destino, true, true), chaves.getPublic(), manifesto,
                assinatura.sign(), "v1", (v, limite) -> new java.io.ByteArrayInputStream(bytes), bytes.length, prazo).orElseThrow();
        byte[] requisicao = ReciboRestauracaoAssinado.requisicao(new PreparacaoRecuperacaoTenant.Artefato(null, backup));
        var intencao = new com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada(
                chave, despacho, 1, 7, "RESTAURACAO", ReciboRestauracaoAssinado.sha256(requisicao), "b".repeat(64));
        var candidato = new com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoRestauracao(
                intencao, 2, 3, "localhost", 3307, "erp_candidato", 1, 1);
        var catalogo = org.mockito.Mockito.mock(com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.class);
        org.mockito.Mockito.when(catalogo.destinoObservacaoRestauracao(chave, despacho)).thenReturn(candidato);
        return new ObservadorRestauracaoTenant(catalogo, (alvo, limite) ->
                new ObservadorRestauracaoTenant.Observacao(destino, true, conteudo, perfil))
                .observar(chave, despacho, backup, prazo).orElseThrow();
    }

    @Test
    void preservaPublicacaoDivergente() throws Exception {
        var evidencia = evidenciaComPerfil();
        var chaves = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var observador = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var publicador = new PublicarReciboRestauracaoTenant(diretorio.toRealPath(), chaves.getPrivate(), observador.getPublic());
        Path recibo = diretorio.resolve(evidencia.despacho() + ".receipt");
        byte[] existente = {42};
        Files.write(recibo, existente);
        assertThrows(IOException.class, () -> publicador.publicar(evidencia, evidencia.autenticar(observador.getPrivate())));
        assertArrayEquals(existente, Files.readAllBytes(recibo));
        assertFalse(Files.exists(diretorio.resolve(evidencia.despacho() + ".sig")));
    }
}
