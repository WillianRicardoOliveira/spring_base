package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.core.tenant.conexao.PreparacaoRecuperacaoTenant.Preparado;

/** Entrada da tarefa segregada. O despacho é resolvido no catálogo, nunca pelo destino do ambiente. */
public final class RestaurarBackupTenant {
    private final FonteTrabalho fonte;

    public RestaurarBackupTenant(FonteTrabalho fonte) {
        this.fonte = Objects.requireNonNull(fonte);
    }

    public boolean executar(UUID despacho) throws IOException {
        if (despacho == null) {
            return false;
        }
        var trabalho = fonte.resolver(despacho);
        if (trabalho == null) {
            return false;
        }
        var preparado = trabalho.preparado();
        var artefato = preparado.artefato();
        var destino = artefato.plano().destino();
        BooleanSupplier vigente = () -> preparado.vigenteParaRestaurar() && trabalho.vigente().getAsBoolean();
        if (artefato.versionado() == null || !destino.equals(trabalho.destino()) || !vigente.getAsBoolean()) {
            return false;
        }
        try (var entrada = artefato.abrir()) {
            if (!vigente.getAsBoolean() || !trabalho.reserva().consumir(despacho) || !vigente.getAsBoolean()) {
                return false;
            }
            if (ExportarBackupMySqlShellTenant.PERFIL.equals(artefato.versionado().perfilConteudo())) {
                trabalho.importador().importarNativo(despacho, destino, artefato.versionado(), entrada, vigente);
            } else {
                trabalho.importador().importar(despacho, destino, entrada, vigente);
            }
            return true;
        }
    }

    @FunctionalInterface
    public interface FonteTrabalho {
        Trabalho resolver(UUID despacho);
    }

    @FunctionalInterface
    public interface Reserva {
        /** Consome atomicamente a autorização de execução original; não admite segunda tentativa. */
        boolean consumir(UUID despacho);
    }

    @FunctionalInterface
    public interface Importador {
        /** Exige TLS, confirmação da identidade, privilégio limitado ao candidato e fluxo no formato aprovado. */
        void importar(UUID despacho, Identidade destino, InputStream entrada, BooleanSupplier vigente) throws IOException;

        /** Carrega somente o pacote autenticado no candidato autorizado; qualquer aviso invalida o efeito. */
        default void importarNativo(UUID despacho, Identidade destino,
                PreflightBackupTenant.ReferenciaVerificada pacote, InputStream entrada, BooleanSupplier vigente)
                throws IOException {
            throw new IOException("Importador nativo autenticado indisponivel.");
        }

        /** Compatibilidade de fonte apenas; a sobrecarga sem referência verificada sempre falha fechada. */
        default void importarNativo(UUID despacho, Identidade destino, InputStream entrada, BooleanSupplier vigente)
                throws IOException {
            throw new IOException("Importador nativo autorizado indisponivel.");
        }
    }

    public record Trabalho(Preparado preparado, Identidade destino, BooleanSupplier vigente,
            Reserva reserva, Importador importador) {
        public Trabalho {
            Objects.requireNonNull(preparado);
            Objects.requireNonNull(destino);
            Objects.requireNonNull(vigente);
            Objects.requireNonNull(reserva);
            Objects.requireNonNull(importador);
        }
    }
}
