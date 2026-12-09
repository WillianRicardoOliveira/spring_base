package com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Origem;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

public final class EvidenciaRevogacaoIdentidadeExterna {
    private EvidenciaRevogacaoIdentidadeExterna() {}

    public static Evento intencao(long tenant, long vinculo, long titular, long revisao) {
        if (revisao <= 0 || revisao == Long.MAX_VALUE) {
            throw new IllegalArgumentException("Revisao de identidade externa invalida.");
        }
        String dados = "dpt-identidade-externa-v1:" + tenant + ":" + vinculo + ":" + titular + ":" + revisao;
        return new Evento(tenant, UUID.nameUUIDFromBytes(dados.getBytes(StandardCharsets.US_ASCII)),
                Tipo.IDENTIDADE_EXTERNA, vinculo, null, null, Origem.EMPRESARIAL,
                null, titular, null, revisao, hash(dados));
    }

    public static String comprovante(Evento evento) {
        return hash("dpt-identidade-externa-revogada-v1:" + evento.id() + ":" + evento.digest()
                + ":" + Math.incrementExact(evento.revisao()));
    }

    public static boolean corresponde(Evento evento, String digest) {
        return evento != null && evento.tipo() == Tipo.IDENTIDADE_EXTERNA && evento.origem() == Origem.EMPRESARIAL
                && evento.revisao() < Long.MAX_VALUE
                && intencao(evento.tenant(), evento.alvo(), evento.atorEmpresarial(), evento.revisao()).equals(evento)
                && comprovante(evento).equals(digest);
    }

    private static String hash(String dados) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(dados.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Digest de seguranca indisponivel.", falha);
        }
    }
}