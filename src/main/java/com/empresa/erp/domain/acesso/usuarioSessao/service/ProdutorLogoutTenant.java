package com.empresa.erp.domain.acesso.usuarioSessao.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;

/** Produtor opt-in. Não deve ser importado antes de a política de assinatura estar pronta. */
public final class ProdutorLogoutTenant {

    private final DiarioRevogacaoTenant diario;
    private final Assinador assinador;

    public ProdutorLogoutTenant(DiarioRevogacaoTenant diario, Assinador assinador) {
        this.diario = Objects.requireNonNull(diario);
        this.assinador = Objects.requireNonNull(assinador);
    }

    Evento reservar(long tenant, long usuario, long sessao, long geracao) {
        return reservar(tenant, usuario, sessao, geracao, usuario);
    }

    Evento reservar(long tenant, long usuario, long sessao, long geracao, long ator) {
        var evento = eventoLogout(tenant, usuario, sessao, geracao, ator);
        if (diario.registrar(evento, assinador.intencao(evento)).isEmpty()) {
            throw new IllegalStateException("Intencao de logout nao confirmada.");
        }
        return evento;
    }

    private static Evento eventoLogout(long tenant, long usuario, long sessao, long geracao, long ator) {
        String identidade = "dpt-logout-v1:" + tenant + ":" + usuario + ":" + sessao + ":" + geracao
                + (ator == usuario ? "" : ":operador:" + ator);
        return new Evento(tenant, UUID.nameUUIDFromBytes(identidade.getBytes(StandardCharsets.US_ASCII)),
                DiarioRevogacaoTenant.Tipo.SESSAO, usuario, sessao, null, DiarioRevogacaoTenant.Origem.EMPRESARIAL,
                null, ator, null, geracao, hash(identidade));
    }

    /** A leitura deve usar identidade dedicada e destino autoritativo comprovado. */
    public boolean recuperar(long tenant, long usuario, long sessao, long geracao, LeitorRecibo leitor) {
        return recuperar(eventoLogout(tenant, usuario, sessao, geracao, usuario), leitor) == EstadoLeitura.VALIDO;
    }

    private EstadoLeitura recuperar(Evento evento, LeitorRecibo leitor) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                || org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Recuperacao exige chamada fora de transacao.");
        }
        diario.autorizarRecuperacaoLogout();
        var leitura = Objects.requireNonNull(leitor.ler(evento));
        EstadoLeitura estado = leitura.estado();
        if (estado == EstadoLeitura.VALIDO
                && (!evento.equals(leitura.evento()) || !recibo(evento).equals(leitura.digest()))) {
            estado = EstadoLeitura.DIVERGENTE;
        }
        return switch (estado) {
            case INDISPONIVEL -> EstadoLeitura.INDISPONIVEL;
            case AUSENTE, DIVERGENTE -> {
                diario.marcarRevogacaoIndeterminada(evento);
                yield estado;
            }
            case VALIDO -> diario.reconciliar(evento, leitura.digest(), assinador.recibo(evento, leitura.digest()))
                    ? EstadoLeitura.VALIDO : EstadoLeitura.DIVERGENTE;
        };
    }

    /** Ao final da varredura, cursor zero permite revisitar pendências em uma próxima chamada. */
    public LoteRecuperacao recuperarPagina(long tenant, long apos, int limite, LeitorRecibo leitor) {
        Objects.requireNonNull(leitor);
        var pendencias = diario.listarLogoutPendente(tenant, apos, limite);
        var resultados = new java.util.EnumMap<EstadoLeitura, Integer>(EstadoLeitura.class);
        int falhas = 0;
        long cursor = apos;
        for (var pendencia : pendencias) {
            Evento evento = eventoLogout(tenant, pendencia.usuario(), pendencia.sessao(),
                    pendencia.geracao(), pendencia.ator());
            if (!evento.id().equals(pendencia.eventoId()) || !evento.digest().equals(pendencia.digestIntencao())) {
                resultados.merge(EstadoLeitura.DIVERGENTE, 1, Integer::sum);
            } else {
                try {
                    resultados.merge(recuperar(evento, leitor), 1, Integer::sum);
                } catch (org.springframework.dao.DataAccessException | IllegalStateException falha) {
                    falhas++;
                }
            }
            cursor = pendencia.sequencia();
        }
        return new LoteRecuperacao(pendencias.size() < limite ? 0 : cursor,
                pendencias.size(), falhas, java.util.Map.copyOf(resultados));
    }

    public record LoteRecuperacao(long cursor, int examinados, int falhas,
            java.util.Map<EstadoLeitura, Integer> resultados) {
        public int confirmados() {
            return resultados.getOrDefault(EstadoLeitura.VALIDO, 0);
        }
    }

    public interface LeitorRecibo {
        LeituraRecibo ler(Evento evento);
    }

    public enum EstadoLeitura {
        INDISPONIVEL, AUSENTE, DIVERGENTE, VALIDO
    }

    public record LeituraRecibo(EstadoLeitura estado, Evento evento, String digest) {
        public LeituraRecibo {
            Objects.requireNonNull(estado);
            if (estado == EstadoLeitura.VALIDO ? evento == null || digest == null : evento != null || digest != null) {
                throw new IllegalArgumentException("Resultado de leitura invalido.");
            }
        }

        public static LeituraRecibo semRecibo(EstadoLeitura estado) {
            return new LeituraRecibo(estado, null, null);
        }

        public static LeituraRecibo valido(Evento evento, String digest) {
            return new LeituraRecibo(EstadoLeitura.VALIDO, evento, digest);
        }
    }

    String recibo(Evento evento) {
        return hash("dpt-logout-revogado-v1:" + evento.id() + ":" + evento.digest());
    }

    void confirmar(Evento evento, String recibo) {
        if (!diario.confirmar(evento, recibo, assinador.recibo(evento, recibo))) {
            throw new IllegalStateException("Logout aguarda reconciliacao do recibo.");
        }
    }

    private static String hash(String dados) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(dados.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Digest de logout indisponivel.");
        }
    }

    public interface Assinador {
        byte[] intencao(Evento evento);
        byte[] recibo(Evento evento, String digest);
    }
}
