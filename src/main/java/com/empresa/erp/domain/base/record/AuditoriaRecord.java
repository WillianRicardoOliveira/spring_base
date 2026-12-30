package com.empresa.erp.domain.base.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import java.time.LocalDateTime;

import com.empresa.erp.domain.base.model.AuditoriaModel;

public record AuditoriaRecord(
        LocalDateTime criadoEm,
        @IdentificadorJson Long criadoPor,
        LocalDateTime atualizadoEm,
        @IdentificadorJson Long atualizadoPor,
        LocalDateTime removidoEm,
        @IdentificadorJson Long removidoPor
) {

    public AuditoriaRecord(AuditoriaModel auditoria) {
        this(
                auditoria.getCriadoEm(),
                auditoria.getCriadoPor(),
                auditoria.getAtualizadoEm(),
                auditoria.getAtualizadoPor(),
                auditoria.getRemovidoEm(),
                auditoria.getRemovidoPor()
        );
    }
}