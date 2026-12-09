package com.empresa.erp.domain.usuario.service;

import java.util.Optional;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;

/** Recupera a confirmação da mudança persistida, sem recuperar ou escrever material de autenticação. */
@Service
@ConditionalOnProperty(prefix = "app.tenant.diario", name = "credenciais-recuperacao-habilitada", havingValue = "true")
public class RecuperacaoAlteracaoCredencialTenant {
    private final DiarioRevogacaoTenant diario;
    private final LeituraAutorizada leitor;
    private final Assinador assinador;

    public RecuperacaoAlteracaoCredencialTenant(DiarioRevogacaoTenant diario, LeituraAutorizada leitor, Assinador assinador) {
        this.diario = diario;
        this.leitor = leitor;
        this.assinador = assinador;
    }

    public boolean recuperar(long tenant, UUID id) {
        return diario.consultarAlteracaoCredencial(tenant, id).filter(evento -> leitor.ler(evento)
                .filter(digest -> EvidenciaAlteracaoCredencial.comprovanteCorresponde(evento, digest))
                .filter(digest -> diario.reconciliar(evento, digest, assinador.recibo(evento, digest)))
                .isPresent()).isPresent();
    }

    public interface LeituraAutorizada {
        /** Lê unicamente recibo EXECUTADA que corresponda à intenção, no destino autoritativo. */
        Optional<String> ler(Evento evento);
    }

    public interface Assinador {
        byte[] recibo(Evento evento, String digest);
    }
}
