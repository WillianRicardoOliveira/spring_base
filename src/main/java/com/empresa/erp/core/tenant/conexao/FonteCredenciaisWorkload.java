package com.empresa.erp.core.tenant.conexao;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;

/** Camada independente do fornecedor para o cliente autenticado por identidade de workload. */
public final class FonteCredenciaisWorkload implements FonteCredenciaisTenantGerenciadasPort {

    private final Cliente cliente;
    private final long prazoNanos;

    public FonteCredenciaisWorkload(Cliente cliente, Duration prazo) {
        this.cliente = Objects.requireNonNull(cliente);
        if (prazo == null || prazo.isZero() || prazo.isNegative() || prazo.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException("Prazo da fonte gerenciada invalido.");
        }
        prazoNanos = prazo.toNanos();
    }

    @Override
    public ResolvedorCredencialBancoTenantPort obter(Escopo escopo) {
        Objects.requireNonNull(escopo);
        return new ResolvedorCredencialBancoTenantPort() {
            @Override
            public Optional<CredencialBancoTenant> resolver(String referencia) {
                if (!valido(referencia)) {
                    return Optional.empty();
                }
                long limite = System.nanoTime() + prazoNanos;
                try {
                    exigirPrazo(limite);
                    var resposta = cliente.lerVigenteAutorizada(escopo, referencia, limite);
                    exigirPrazo(limite);
                    return resposta.map(vigente -> {
                        if (vigente.escopo() != escopo || !referencia.equals(vigente.referencia())
                                || vigente.credencial() == null) {
                            throw indisponivel();
                        }
                        return vigente.credencial();
                    });
                } catch (RuntimeException falha) {
                    throw indisponivel();
                }
            }

            @Override
            public boolean confirmarAutorizacao(String referencia, String versao) {
                if (!valido(referencia) || !valido(versao)) {
                    return false;
                }
                long limite = System.nanoTime() + prazoNanos;
                try {
                    exigirPrazo(limite);
                    var autorizacao = cliente.confirmar(escopo, referencia, versao, limite);
                    exigirPrazo(limite);
                    if (autorizacao.escopo() != escopo || !referencia.equals(autorizacao.referencia())
                            || !versao.equals(autorizacao.versao())) {
                        throw indisponivel();
                    }
                    return autorizacao.permitida();
                } catch (RuntimeException falha) {
                    throw indisponivel();
                }
            }
        };
    }

    private static boolean valido(String valor) {
        return valor != null && !valor.isBlank() && valor.length() <= 255
                && valor.chars().noneMatch(Character::isISOControl);
    }

    private static void exigirPrazo(long limite) {
        if (limite - System.nanoTime() <= 0 || Thread.currentThread().isInterrupted()) {
            throw indisponivel();
        }
    }

    private static IllegalStateException indisponivel() {
        return new IllegalStateException("Fonte gerenciada de credenciais indisponivel.");
    }

    /**
     * Conector do fornecedor. Exige identidade de workload, autenticação do serviço remoto
     * e privilégios de leitura restritos ao escopo. O prazo monotônico cobre todo o I/O
     * e retentativas. A ausência só é devolvida quando confirmada pela fonte.
     */
    public interface Cliente {
        Optional<Vigente> lerVigenteAutorizada(Escopo escopo, String referencia, long limiteNanoTime);
        Autorizacao confirmar(Escopo escopo, String referencia, String versao, long limiteNanoTime);
    }

    public record Vigente(Escopo escopo, String referencia, CredencialBancoTenant credencial) {
        @Override
        public String toString() {
            return "Vigente[conteudo=REDACTED]";
        }
    }

    public record Autorizacao(Escopo escopo, String referencia, String versao, boolean permitida) {
        @Override
        public String toString() {
            return "Autorizacao[conteudo=REDACTED]";
        }
    }
}
