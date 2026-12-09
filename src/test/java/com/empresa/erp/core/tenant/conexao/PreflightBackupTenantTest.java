package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Manifesto;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.ObservacaoDestino;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Plano;

import tools.jackson.databind.json.JsonMapper;

class PreflightBackupTenantTest {

    @Test
    void exigeIntegridadeDoArtefatoEDestinoNovoAutorizado() throws Exception {
        var uuid = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var origem = new Identidade(2, 3, uuid, "erpdptorigem");
        var destino = new Identidade(2, 4, uuid, "erpdptrecuperacao");
        var plano = new Plano(origem, destino, "11");
        var autorizado = new ObservacaoDestino(destino, true, true);
        byte[] conteudo = "artefato-sintetico".getBytes(StandardCharsets.US_ASCII);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(conteudo));
        byte[] manifesto = JsonMapper.builder().build().writeValueAsBytes(
                new Manifesto("dpt-backup-tenant-v1", origem, "11", true, conteudo.length, hash));
        var par = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var assinador = Signature.getInstance("Ed25519");
        assinador.initSign(par.getPrivate());
        assinador.update(manifesto);
        byte[] assinatura = assinador.sign();
        var preflight = new PreflightBackupTenant();
        long expira = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        assertTrue(preflight.verificar(plano, autorizado, par.getPublic(), manifesto, assinatura,
                new ByteArrayInputStream(conteudo), 1024, expira));

        byte[] alterado = conteudo.clone();
        alterado[0] ^= 1;
        assertFalse(preflight.verificar(plano, autorizado, par.getPublic(), manifesto, assinatura,
                new ByteArrayInputStream(alterado), 1024, expira));
        assertFalse(preflight.verificar(plano, autorizado, par.getPublic(), manifesto, assinatura,
                new ByteArrayInputStream(java.util.Arrays.copyOf(conteudo, conteudo.length + 1)), 1024, expira));
        assertFalse(preflight.verificar(plano, new ObservacaoDestino(destino, true, false),
                par.getPublic(), manifesto, assinatura, new ByteArrayInputStream(conteudo), 1024, expira));
        var divergente = new Identidade(99, 4, uuid, "erpdptrecuperacao");
        assertFalse(preflight.verificar(plano, new ObservacaoDestino(divergente, true, true),
                par.getPublic(), manifesto, assinatura, new ByteArrayInputStream(conteudo), 1024, expira));
    }
}
