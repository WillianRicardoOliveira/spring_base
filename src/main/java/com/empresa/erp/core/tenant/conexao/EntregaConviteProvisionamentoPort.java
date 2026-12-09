package com.empresa.erp.core.tenant.conexao;

import java.time.LocalDateTime;
import java.util.UUID;

/** Transporte explícito de onboarding. Nenhuma chamada implícita ao SMTP convencional. */
public interface EntregaConviteProvisionamentoPort {

    /** Usa a chave de idempotência quando suportada. Prazo e falhas são tratados sem registrar o token. */
    Resultado entregar(UUID chaveIdempotencia, long operacaoId, String subdominio, String destinatario,
            String organizacao, String token, LocalDateTime expiraUtc, long prazoRestanteMillis);

    enum Resultado {
        CONFIRMADO, RECUSADO, INDETERMINADO
    }
}
