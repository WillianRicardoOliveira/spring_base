package com.empresa.erp.domain.usuario.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Origem;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

/** Evidência de uma mudança já persistida. Nenhum material de credencial participa do comprovante. */
public final class EvidenciaAlteracaoCredencial {
    private EvidenciaAlteracaoCredencial() {
    }

    /**
     * O chamador fornece a operação já autorizada e a revisão lida na unidade empresarial.
     * O identificador da operação deve permanecer estável durante a recuperação.
     */
    public static Evento intencao(java.util.UUID operacao, long tenant, long usuario, long ator, long revisao) {
        return intencao("dpt-credencial-intencao-v1:", operacao, tenant, usuario, ator, revisao);
    }

    public static Evento intencaoRecuperacao(java.util.UUID operacao, long tenant, long usuario, long revisao) {
        return intencao("dpt-credencial-reset-intencao-v1:", operacao, tenant, usuario, usuario, revisao);
    }

    private static Evento intencao(String dominio, java.util.UUID operacao, long tenant, long usuario, long ator, long revisao) {
        if (operacao == null || tenant <= 0 || usuario <= 0 || ator <= 0 || revisao <= 0 || revisao == Long.MAX_VALUE) {
            throw new IllegalArgumentException("Intencao de credencial invalida.");
        }
        String identidade = dominio + operacao + ":" + tenant + ":" + usuario
                + ":" + ator + ":" + revisao;
        byte[] dados = identidade.getBytes(StandardCharsets.US_ASCII);
        return new Evento(tenant, java.util.UUID.nameUUIDFromBytes(dados), Tipo.CREDENCIAL_USUARIO, usuario,
                null, null, Origem.EMPRESARIAL, null, ator, null, revisao, sha256(dados));
    }

    /** O produtor deve usar a revisão observada sob bloqueio na mesma transação da mudança. */
    public static boolean permiteAlteracao(Evento evento, long tenant, long usuario, long revisaoVigente) {
        return eventoEmpresarial(evento) && evento.tenant() == tenant && evento.alvo() == usuario
                && evento.revisao() == revisaoVigente && revisaoVigente < Long.MAX_VALUE;
    }

    public static String comprovante(Evento evento, long revisaoResultante) {
        if (evento == null || !permiteAlteracao(evento, evento.tenant(), evento.alvo(), evento.revisao())
                || revisaoResultante != evento.revisao() + 1) {
            throw new IllegalArgumentException("Revisao de credencial incompativel.");
        }
        String identidade = "dpt-credencial-alterada-v1:" + evento.id() + ":" + evento.tenant() + ":"
                + evento.alvo() + ":" + evento.atorEmpresarial() + ":" + evento.digest() + ":" + revisaoResultante;
        return sha256(identidade.getBytes(StandardCharsets.US_ASCII));
    }

    private static String sha256(byte[] dados) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dados));
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Digest de comprovante indisponivel.", falha);
        }
    }

    public static boolean comprovanteCorresponde(Evento evento, String digest) {
        return eventoEmpresarial(evento) && evento.revisao() < Long.MAX_VALUE
                && comprovante(evento, evento.revisao() + 1).equals(digest);
    }

    /**
     * A revisão idêntica ao piso não autentica por si só o estado restaurado.
     * Sem prova do estado final ou histórico completo o acesso deve permanecer contido.
     */
    public static boolean exigeRedefinicaoSegura(Long revisaoObservada, Long pisoAutenticado,
            boolean estadoFinalAutenticado) {
        return revisaoObservada == null || pisoAutenticado == null || pisoAutenticado <= 0
                || revisaoObservada < pisoAutenticado || !estadoFinalAutenticado;
    }

    private static boolean eventoEmpresarial(Evento evento) {
        return evento != null && evento.tipo() == Tipo.CREDENCIAL_USUARIO && evento.origem() == Origem.EMPRESARIAL;
    }
}
