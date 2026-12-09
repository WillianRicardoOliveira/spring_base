package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.springframework.context.annotation.Bean;

/** Importação explícita, condicionada à presença das fontes confiáveis de infraestrutura. */
public class ConfiguracaoEvidenciaEncerramentoTenant {

    @Bean
    EvidenciaEncerramentoTenantPort evidenciaEncerramentoTenant(FonteInventario inventario, FonteDrenagem drenagem) {
        return alvo -> {
            Inventario observado = inventario.observarInventario(alvo);
            if (observado == null || !alvo.equals(observado.alvo()) || !observado.completo()
                    || observado.recursos().isEmpty() || observado.recursos().size() > 256) {
                return null;
            }
            Set<ChaveRecurso> chaves = new HashSet<>();
            for (Propriedade propriedade : observado.recursos()) {
                var recurso = propriedade.recurso();
                if (propriedade.tenant() != alvo.tenant() || propriedade.localizacao() != alvo.localizacao()
                        || !chaves.add(new ChaveRecurso(recurso.tipo(), recurso.referencia()))
                        || (propriedade.preservar() && recurso.situacao() == EvidenciaEncerramentoTenantPort.Situacao.RETIRADO)
                        || (!propriedade.preservar() && recurso.situacao() == EvidenciaEncerramentoTenantPort.Situacao.PRESERVADO)) {
                    return null;
                }
            }
            Drenagem estado = drenagem.observarDrenagem(alvo);
            boolean bloqueada = estado != null && alvo.equals(estado.alvo()) && estado.emissaoBloqueada();
            boolean drenada = drenagemConcluida(alvo, estado);
            return new EvidenciaEncerramentoTenantPort.Evidencia(alvo, true, bloqueada, drenada,
                    observado.recursos().stream().map(Propriedade::recurso).toList());
        };
    }

    public static boolean drenagemConcluida(EvidenciaEncerramentoTenantPort.Alvo esperado, Drenagem estado) {
        if (esperado == null || estado == null || !esperado.equals(estado.alvo()) || !estado.emissaoBloqueada()
                || !estado.inventarioInstanciasCompleto() || estado.instanciasEsperadas().isEmpty()) {
            return false;
        }
        Set<String> confirmadas = new HashSet<>();
        for (ConfirmacaoInstancia confirmacao : estado.confirmacoes()) {
            if (!estado.alvo().equals(confirmacao.alvo()) || !confirmacao.recursosEncerrados()
                    || !confirmadas.add(confirmacao.identidade())) {
                return false;
            }
        }
        return confirmadas.equals(estado.instanciasEsperadas());
    }

    /** Retorna somente observações autenticadas, limitadas em tempo e vinculadas ao alvo. */
    public interface FonteInventario {
        Inventario observarInventario(EvidenciaEncerramentoTenantPort.Alvo alvo);
    }

    /**
     * Confirma o bloqueio no banco autoritativo e a drenagem por identidade da instância.
     * Instância indisponível continua esperada até a confirmação autenticada de encerramento
     * de seus recursos. Timeout ou ausência de telemetria não são confirmações.
     */
    public interface FonteDrenagem {
        Drenagem observarDrenagem(EvidenciaEncerramentoTenantPort.Alvo alvo);
    }

    public record Inventario(EvidenciaEncerramentoTenantPort.Alvo alvo, boolean completo,
            List<Propriedade> recursos) {
        public Inventario {
            recursos = List.copyOf(recursos);
        }
    }

    public record Propriedade(long tenant, long localizacao, boolean preservar,
            EvidenciaEncerramentoTenantPort.Recurso recurso) {
        public Propriedade {
            Objects.requireNonNull(recurso);
        }
    }

    public record Drenagem(EvidenciaEncerramentoTenantPort.Alvo alvo, boolean emissaoBloqueada,
            boolean inventarioInstanciasCompleto, Set<String> instanciasEsperadas, List<ConfirmacaoInstancia> confirmacoes) {
        public Drenagem {
            instanciasEsperadas = Set.copyOf(instanciasEsperadas);
            confirmacoes = List.copyOf(confirmacoes);
        }
    }

    public record ConfirmacaoInstancia(EvidenciaEncerramentoTenantPort.Alvo alvo, String identidade,
            boolean recursosEncerrados) {
        public ConfirmacaoInstancia {
            if (identidade == null || identidade.isBlank()) {
                throw new IllegalArgumentException("Identidade de instancia invalida.");
            }
        }
    }

    private record ChaveRecurso(EvidenciaEncerramentoTenantPort.Tipo tipo, String referencia) {
    }
}
