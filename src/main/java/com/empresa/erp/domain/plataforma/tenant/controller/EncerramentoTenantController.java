package com.empresa.erp.domain.plataforma.tenant.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.plataforma.tenant.service.EncerramentoTenantService;
import com.empresa.erp.domain.plataforma.tenant.service.EncerramentoTenantService.Resultado;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Tipo;
import com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant;

import jakarta.validation.constraints.Positive;

@RestController
@PreAuthorize("hasAuthority('PLATAFORMA_TENANT_ENCERRAR')")
public class EncerramentoTenantController {

    private final EncerramentoTenantService service;

    public EncerramentoTenantController(EncerramentoTenantService service) {
        this.service = service;
    }

    @PostMapping("/plataforma/tenant/{tenant}/encerramento")
    public ResponseEntity<Resposta> admitir(@PathVariable @Positive long tenant,
            @RequestHeader("Idempotency-Key") String chave) {
        return resposta(service.admitir(tenant, chave));
    }

    @PostMapping("/plataforma/tenant/{tenant}/encerramento/revisoes/{revisao}/reconciliacao")
    public ResponseEntity<Resposta> reconciliar(@PathVariable @Positive long tenant, @PathVariable @Positive long revisao) {
        return resposta(service.reconciliar(tenant, revisao));
    }

    @PostMapping("/plataforma/tenant/{tenant}/encerramento/revisoes/{revisao}/recursos/{tipo}/{referencia}/retirada")
    public ResponseEntity<RespostaRetirada> retirar(@PathVariable @Positive long tenant,
            @PathVariable @Positive long revisao, @PathVariable Tipo tipo, @PathVariable String referencia) {
        var resultado = service.retirar(tenant, revisao, tipo, referencia);
        return ResponseEntity.status(switch (resultado) {
            case CONFIRMADO -> HttpStatus.OK;
            case INELEGIVEL -> HttpStatus.CONFLICT;
            case INDETERMINADO, RECONCILIACAO -> HttpStatus.ACCEPTED;
            case INDISPONIVEL -> HttpStatus.SERVICE_UNAVAILABLE;
        }).cacheControl(CacheControl.noStore()).body(new RespostaRetirada(resultado));
    }

    public record RespostaRetirada(ExecutorRetiradaEncerramentoTenant.Resultado resultado) {
    }

    private static ResponseEntity<Resposta> resposta(Resultado resultado) {
        return ResponseEntity.status(switch (resultado) {
            case ADMITIDO, PENDENTE -> HttpStatus.ACCEPTED;
            case JA_ADMITIDO, ENCERRADO -> HttpStatus.OK;
            case INELEGIVEL, CONFLITO -> HttpStatus.CONFLICT;
            case INDISPONIVEL -> HttpStatus.SERVICE_UNAVAILABLE;
        }).cacheControl(CacheControl.noStore()).body(new Resposta(resultado));
    }

    public record Resposta(Resultado resultado) {
    }
}
