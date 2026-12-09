package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.domain.plataforma.tenant.service.AcionadorManutencaoTenant.PlanoRecuperacao;
import com.empresa.erp.domain.plataforma.tenant.service.AcionadorManutencaoTenant.Restauracao;

/** Delega somente ao executor isolado resolvido para o despacho e o destino candidato. */
public final class AdaptadorRestauracaoTenant implements Restauracao {
    private final FonteExecutor fonte;

    public AdaptadorRestauracaoTenant(FonteExecutor fonte) {
        this.fonte = Objects.requireNonNull(fonte);
    }

    @Override
    public String restaurar(PlanoRecuperacao plano, UUID despacho, BooleanSupplier vigente) {
        if (plano == null || despacho == null || vigente == null || !vigente.getAsBoolean()) {
            return null;
        }
        var preparado = plano.preparado();
        var artefato = preparado.artefato();
        BooleanSupplier autorizado = () -> vigente.getAsBoolean() && preparado.vigenteParaRestaurar();
        if (!autorizado.getAsBoolean()) {
            return null;
        }
        Identidade candidato = artefato.plano().destino();
        var destino = fonte.resolver(plano, despacho);
        if (destino == null || !candidato.equals(destino.identidade())) {
            return null;
        }
        try (InputStream entrada = artefato.abrir()) {
            if (!autorizado.getAsBoolean()) {
                return null;
            }
            return destino.executor().restaurar(despacho, candidato, artefato.sha256(), entrada, autorizado);
        } catch (IOException falha) {
            return null;
        }
    }

    /** Resolve pelo catálogo e pela prova atual de propriedade. Ausência implica recusa. */
    @FunctionalInterface
    public interface FonteExecutor {
        DestinoAutorizado resolver(PlanoRecuperacao plano, UUID despacho);
    }

    public record DestinoAutorizado(Identidade identidade, Executor executor) {
        public DestinoAutorizado {
            Objects.requireNonNull(identidade);
            Objects.requireNonNull(executor);
        }
    }

    /** Confere a identidade efetiva e a posse antes do efeito. Retorna somente recibo autenticável. */
    @FunctionalInterface
    public interface Executor {
        String restaurar(UUID despacho, Identidade destino, String sha256, InputStream entrada,
                BooleanSupplier vigente) throws IOException;
    }
}
