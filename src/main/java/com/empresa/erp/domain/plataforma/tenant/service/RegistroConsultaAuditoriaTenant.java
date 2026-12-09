package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Finalidade;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Trilha;

/** Barreira interna de entrega. Sem composição operacional até aprovação do destino durável. */
final class RegistroConsultaAuditoriaTenant {
    enum Resultado { AUTORIZADA, NEGADA, RESPOSTA_PREPARADA }

    record Evento(UUID id, UUID correlacao, Long ator, Long tenant, Trilha trilha, Finalidade finalidade,
            java.time.Instant inicio, java.time.Instant fim, Integer mascara, Integer limite, Resultado resultado, UUID concessao) {
        Evento(UUID id, UUID correlacao, Long ator, Long tenant, Trilha trilha, Finalidade finalidade,
                java.time.Instant inicio, java.time.Instant fim, Integer mascara, Integer limite, Resultado resultado) {
            this(id, correlacao, ator, tenant, trilha, finalidade, inicio, fim, mascara, limite, resultado, null);
        }
        Evento {
            Objects.requireNonNull(id);
            Objects.requireNonNull(resultado);
            Objects.requireNonNull(correlacao);
            if ((ator != null && ator <= 0) || (tenant != null && tenant <= 0)
                    || (resultado == Resultado.NEGADA && (tenant != null || trilha != null || finalidade != null
                            || inicio != null || fim != null || mascara != null || limite != null || concessao != null))
                    || (resultado != Resultado.NEGADA && (concessao == null || ator == null || tenant == null || trilha == null
                            || finalidade == null || inicio == null || fim == null || !inicio.isBefore(fim)
                            || inicio.getNano() % 1000 != 0 || fim.getNano() % 1000 != 0
                            || mascara == null || mascara < 1 || mascara > 31 || limite == null || limite < 1 || limite > 100))) {
                throw new IllegalArgumentException("Evento de consulta invalido.");
            }
        }
    }

    @FunctionalInterface
    interface DestinoDuravel {
        /** Retorna true somente depois de confirmar a persistência pelo identificador. */
        boolean registrar(Evento evento);
    }

    static <T> Optional<List<T>> ler(long ator, boolean plataforma, boolean autoridadeVigente, boolean operador,
            AutorizacaoConsultaAuditoriaTenant.Escopo escopo, AutorizacaoConsultaAuditoriaTenant.Consulta consulta,
            java.time.Instant agora, DestinoDuravel destino, Function<AutorizacaoConsultaAuditoriaTenant.Consulta, List<T>> leitura) {
        return ler(null, ator, plataforma, autoridadeVigente, operador, escopo, consulta, agora, destino, leitura);
    }

    static <T> Optional<List<T>> ler(UUID concessao, long ator, boolean plataforma, boolean autoridadeVigente,
            boolean operador, AutorizacaoConsultaAuditoriaTenant.Escopo escopo,
            AutorizacaoConsultaAuditoriaTenant.Consulta consulta, java.time.Instant agora,
            DestinoDuravel destino, Function<AutorizacaoConsultaAuditoriaTenant.Consulta, List<T>> leitura) {
        boolean permitida = concessao != null && AutorizacaoConsultaAuditoriaTenant.permite(
                ator, plataforma, autoridadeVigente, operador, escopo, consulta, agora);
        var correlacao = UUID.randomUUID();
        var evento = permitida
                ? evento(concessao, correlacao, ator, consulta, Resultado.AUTORIZADA)
                : new Evento(UUID.randomUUID(), correlacao, plataforma && ator > 0 ? ator : null,
                        null, null, null, null, null, null, null, Resultado.NEGADA);
        if (destino == null || !destino.registrar(evento) || !permitida) {
            return Optional.empty();
        }
        List<T> lidos = leitura.apply(consulta);
        if (lidos == null || lidos.size() > consulta.limite()) {
            return Optional.empty();
        }
        List<T> dados = List.copyOf(lidos);
        if (!destino.registrar(evento(concessao, correlacao, ator, consulta, Resultado.RESPOSTA_PREPARADA))) {
            return Optional.empty();
        }
        return Optional.of(dados);
    }

    static Optional<List<LeituraAuditoriaManutencaoMySql.Linha>> lerManutencao(UUID concessao, long ator,
            boolean plataforma, boolean autoridadeVigente, boolean operador,
            AutorizacaoConsultaAuditoriaTenant.Escopo escopo, AutorizacaoConsultaAuditoriaTenant.Consulta consulta,
            java.time.Instant agora, DestinoDuravel destino, LeituraAuditoriaManutencaoMySql leitor,
            LeituraAuditoriaManutencaoMySql.Cursor cursor) {
        if (leitor == null || !LeituraAuditoriaManutencaoMySql.aceita(consulta, cursor)) {
            return Optional.empty();
        }
        return ler(concessao, ator, plataforma, autoridadeVigente, operador, escopo, consulta, agora,
                destino, autorizada -> leitor.ler(autorizada, cursor));
    }

    private static Evento evento(UUID concessao, UUID correlacao, long ator, AutorizacaoConsultaAuditoriaTenant.Consulta consulta,
            Resultado resultado) {
        int mascara = 0;
        for (var campo : consulta.campos()) {
            mascara |= switch (campo) {
                case OCORRIDO_EM -> 1;
                case EVENTO -> 2;
                case RESULTADO -> 4;
                case ATOR_ID -> 8;
                case CORRELACAO -> 16;
            };
        }
        return new Evento(UUID.randomUUID(), correlacao, ator, consulta.tenant(), consulta.trilha(),
                consulta.finalidade(), consulta.inicio(), consulta.fim(), mascara, consulta.limite(), resultado, concessao);
    }

    private RegistroConsultaAuditoriaTenant() {}
}
