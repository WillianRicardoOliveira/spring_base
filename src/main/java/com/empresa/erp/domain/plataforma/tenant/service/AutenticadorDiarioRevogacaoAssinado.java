package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Clock;
import java.util.Objects;
import java.util.function.Function;

import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Autenticador;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;

/** Verifica o envelope do produtor autorizado; a política de chaves é externa. */
public final class AutenticadorDiarioRevogacaoAssinado implements Autenticador {

    private static final int TAMANHO_PROVA = Long.BYTES + 64;
    private static final long MAXIMA_IDADE_SEGUNDOS = 60;

    private final Function<Evento, PublicKey> politicaDeChaves;
    private final Clock relogio;
    private final Function<Evento, PublicKey> politicaEncerramento;

    public AutenticadorDiarioRevogacaoAssinado(Function<Evento, PublicKey> politicaDeChaves, Clock relogio) {
        this(politicaDeChaves, evento -> null, relogio);
    }

    public AutenticadorDiarioRevogacaoAssinado(Function<Evento, PublicKey> politicaDeChaves,
            Function<Evento, PublicKey> politicaEncerramento, Clock relogio) {
        this.politicaDeChaves = Objects.requireNonNull(politicaDeChaves);
        this.politicaEncerramento = Objects.requireNonNull(politicaEncerramento);
        this.relogio = Objects.requireNonNull(relogio);
    }

    @Override
    public boolean intencaoAutorizada(Evento evento, byte[] prova) {
        return validar(evento, "", prova);
    }

    @Override
    public boolean reciboConfirmado(Evento evento, String recibo, byte[] prova) {
        return recibo != null && recibo.matches("[0-9a-f]{64}") && validar(evento, recibo, prova);
    }

    public boolean ausenciaDeEfeitoConfirmada(Evento evento, EncerramentoSemEfeitoVinculo.Observacao observacao,
            EncerramentoSemEfeitoVinculo.Destino destino, byte[] prova) {
        if (!EncerramentoSemEfeitoVinculo.corresponde(evento, observacao, destino)) {
            return false;
        }
        return verificar(evento, prova, politicaEncerramento, emitido -> mensagemSemEfeito(observacao, emitido));
    }

    static byte[] mensagemSemEfeito(EncerramentoSemEfeitoVinculo.Observacao observacao, long emitido) {
        var destino = observacao.destino();
        return String.join("\n", "dpt-diario-vinculo-nao-executado-v1", Long.toString(emitido),
                Long.toString(destino.tenant()), Long.toString(destino.localizacao()), destino.instancia().toString(),
                Long.toString(destino.revisaoCatalogo()), observacao.evento().toString(), observacao.digestIntencao(),
                Long.toString(observacao.usuario()), Long.toString(observacao.vinculo()), Long.toString(observacao.organizacao()),
                Long.toString(observacao.revisaoObservada()), Boolean.toString(observacao.vinculoAtivo()),
                observacao.bloqueioSha256()).getBytes(StandardCharsets.US_ASCII);
    }

    private boolean validar(Evento evento, String recibo, byte[] prova) {
        return verificar(evento, prova, politicaDeChaves, emitido -> mensagem(evento, recibo, emitido));
    }

    private boolean verificar(Evento evento, byte[] prova, Function<Evento, PublicKey> politica,
            java.util.function.LongFunction<byte[]> mensagem) {
        if (evento == null || prova == null || prova.length != TAMANHO_PROVA) {
            return false;
        }
        var envelope = ByteBuffer.wrap(prova.clone());
        long emitido = envelope.getLong();
        long agora = relogio.instant().getEpochSecond();
        if (emitido <= 0 || emitido > agora || agora - emitido > MAXIMA_IDADE_SEGUNDOS) {
            return false;
        }
        try {
            PublicKey chave = politica.apply(evento);
            if (chave == null) {
                return false;
            }
            var assinatura = Signature.getInstance("Ed25519");
            assinatura.initVerify(chave);
            assinatura.update(mensagem.apply(emitido));
            byte[] valor = new byte[64];
            envelope.get(valor);
            return assinatura.verify(valor);
        } catch (GeneralSecurityException | RuntimeException falha) {
            return false;
        }
    }

    static byte[] mensagem(Evento evento, String recibo, long emitido) {
        return String.join("\n", "dpt-diario-revogacao-v1", recibo.isEmpty() ? "INTENCAO" : "RECIBO",
                Long.toString(emitido), Long.toString(evento.tenant()), evento.id().toString(), evento.tipo().name(),
                Long.toString(evento.alvo()), Objects.toString(evento.relacionado(), ""), Objects.toString(evento.organizacao(), ""),
                evento.origem().name(), Objects.toString(evento.atorCentral(), ""), Objects.toString(evento.atorEmpresarial(), ""),
                Objects.toString(evento.atorSistema(), ""), Long.toString(evento.revisao()), evento.digest(), recibo)
                .getBytes(StandardCharsets.US_ASCII);
    }
}
