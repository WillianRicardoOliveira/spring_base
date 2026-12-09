package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Clock;
import java.util.Objects;

import com.empresa.erp.domain.plataforma.tenant.service.ReservaGeracaoRecuperacaoTenant.Marco;
import com.empresa.erp.domain.plataforma.tenant.service.ReservaGeracaoRecuperacaoTenant.Testemunho;

/** Valida as respostas do testemunho fora da trilha restaurável; o transporte é fornecido pela infraestrutura. */
public final class TestemunhoGeracaoAssinado implements Testemunho {

    private static final byte CONSULTA = 1;
    private static final byte CONFIRMACAO = 2;
    private static final byte DESFECHOS = 3;
    private static final long VALIDADE_SEGUNDOS = 60;

    private final Transporte transporte;
    private final PublicKey chave;
    private final Clock relogio;

    public TestemunhoGeracaoAssinado(Transporte transporte, PublicKey chave, Clock relogio) {
        this.transporte = Objects.requireNonNull(transporte);
        this.chave = Objects.requireNonNull(chave);
        this.relogio = Objects.requireNonNull(relogio);
    }

    @Override
    public Marco consultar(long tenant) {
        if (tenant <= 0) {
            return null;
        }
        var desafio = java.util.UUID.randomUUID();
        return validar(transporte.consultar(tenant, desafio), CONSULTA, tenant, 0, 0, desafio);
    }

    @Override
    public Marco confirmar(Marco anterior, Marco reserva, long operacao, long revisao) {
        if (anterior == null || reserva == null || operacao <= 0 || revisao <= 0
                || anterior.tenant() != reserva.tenant() || !anterior.ancora().equals(reserva.ancora())
                || anterior.versao() != reserva.versao() || anterior.sequencia() != reserva.sequencia()
                || anterior.geracao() == Long.MAX_VALUE || reserva.geracao() != anterior.geracao() + 1) {
            return null;
        }
        var desafio = java.util.UUID.randomUUID();
        var resposta = validar(transporte.confirmar(anterior, reserva, operacao, revisao, desafio),
                CONFIRMACAO, reserva.tenant(), operacao, revisao, desafio);
        return reserva.equals(resposta) ? resposta : null;
    }

    /**
     * Exige compromisso produzido fora do banco recuperado e vinculado à operação.
     * Respostas da confirmação de geração não são aceitas neste domínio.
     */
    @Override
    public boolean confirmaDesfechos(Marco esperado, long operacao, long revisao, String digestDiario) {
        if (esperado == null || operacao <= 0 || revisao <= 0
                || digestDiario == null || !digestDiario.matches("[0-9a-f]{64}")) {
            return false;
        }
        var desafio = java.util.UUID.randomUUID();
        var resultado = transporte.consultarDesfechos(esperado, operacao, revisao, desafio);
        if (resultado == null || !digestDiario.equals(resultado.digest())) {
            return false;
        }
        Resposta resposta = resultado.resposta();
        if (!esperado.equals(resposta.marco()) || resposta.operacao() != operacao
                || resposta.revisao() != revisao || !desafio.equals(resposta.desafio())) {
            return false;
        }
        long agora = relogio.instant().getEpochSecond();
        if (resposta.emitidoEm() <= 0 || resposta.emitidoEm() > agora || agora - resposta.emitidoEm() > VALIDADE_SEGUNDOS) {
            return false;
        }
        try {
            var assinatura = Signature.getInstance("Ed25519");
            assinatura.initVerify(chave);
            assinatura.update(mensagem(DESFECHOS, resposta));
            assinatura.update(java.util.HexFormat.of().parseHex(resultado.digest()));
            return assinatura.verify(resposta.assinatura());
        } catch (GeneralSecurityException falha) {
            return false;
        }
    }

    private Marco validar(Resposta resposta, byte tipo, long tenant, long operacao, long revisao,
            java.util.UUID desafio) {
        if (resposta == null || resposta.marco().tenant() != tenant || resposta.operacao() != operacao
                || resposta.revisao() != revisao || !desafio.equals(resposta.desafio())) {
            return null;
        }
        long agora = relogio.instant().getEpochSecond();
        if (resposta.emitidoEm() <= 0 || resposta.emitidoEm() > agora || agora - resposta.emitidoEm() > VALIDADE_SEGUNDOS) {
            return null;
        }
        try {
            var assinatura = Signature.getInstance("Ed25519");
            assinatura.initVerify(chave);
            assinatura.update(mensagem(tipo, resposta));
            return assinatura.verify(resposta.assinatura()) ? resposta.marco() : null;
        } catch (GeneralSecurityException falha) {
            return null;
        }
    }

    static byte[] mensagem(byte tipo, Resposta resposta) {
        Marco m = resposta.marco();
        return ByteBuffer.allocate(1 + 11 * Long.BYTES).put(tipo)
                .putLong(m.tenant()).putLong(m.ancora().getMostSignificantBits()).putLong(m.ancora().getLeastSignificantBits())
                .putLong(m.versao()).putLong(m.geracao()).putLong(m.sequencia())
                .putLong(resposta.operacao()).putLong(resposta.revisao()).putLong(resposta.emitidoEm())
                .putLong(resposta.desafio().getMostSignificantBits()).putLong(resposta.desafio().getLeastSignificantBits()).array();
    }

    /** O destino aplica monotonicidade durável por comparação e troca, com prazo finito. */
    public interface Transporte {
        Resposta consultar(long tenant, java.util.UUID desafio);

        default RespostaDesfechos consultarDesfechos(Marco marco, long operacao, long revisao, java.util.UUID desafio) {
            return null;
        }
        Resposta confirmar(Marco anterior, Marco reserva, long operacao, long revisao, java.util.UUID desafio);
    }

    public record RespostaDesfechos(Resposta resposta, String digest) {
        public RespostaDesfechos {
            Objects.requireNonNull(resposta);
            if (digest == null || !digest.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Compromisso do diario invalido.");
            }
        }
    }

    public record Resposta(Marco marco, long operacao, long revisao, long emitidoEm, java.util.UUID desafio, byte[] assinatura) {
        public Resposta {
            Objects.requireNonNull(marco);
            Objects.requireNonNull(desafio);
            if (assinatura == null || assinatura.length != 64) {
                throw new IllegalArgumentException("Atestado de geracao invalido.");
            }
            assinatura = assinatura.clone();
        }

        @Override
        public byte[] assinatura() {
            return assinatura.clone();
        }
    }
}
