package com.empresa.erp.domain.plataforma.tenant.controller;

import com.empresa.erp.core.contrato.IdentificadorJson;

import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.core.tenant.conexao.ResgateConviteProvisionamentoPort;
import com.empresa.erp.domain.plataforma.organizacao.convite.record.ConviteOrganizacaoRecord;
import com.empresa.erp.domain.plataforma.tenant.service.AdmissaoProvisionamentoTenantService;
import com.empresa.erp.domain.plataforma.tenant.service.AtivacaoTenantService;

import com.empresa.erp.domain.plataforma.tenant.service.ReconciliacaoProvisionamentoTenantService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/plataforma/tenant/{tenantId}/provisionamentos")
public class ProvisionamentoTenantPlataformaController {

    private final AdmissaoProvisionamentoTenantService admissao;
    private final AtivacaoTenantService ativacao;
    private final ReconciliacaoProvisionamentoTenantService reconciliacao;

    private final ObjectProvider<ResgateConviteProvisionamentoPort> resgate;

    public ProvisionamentoTenantPlataformaController(AdmissaoProvisionamentoTenantService admissao,
            AtivacaoTenantService ativacao, ReconciliacaoProvisionamentoTenantService reconciliacao,
            ObjectProvider<ResgateConviteProvisionamentoPort> resgate) {
        this.admissao = admissao;
        this.ativacao = ativacao;
        this.reconciliacao = reconciliacao;
        this.resgate = resgate;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('PLATAFORMA_TENANT_PROVISIONAR')")
    public ResponseEntity<ResultadoComando> admitir(@PathVariable @Positive long tenantId,
            @RequestBody @Valid DadosAdmissao dados) {
        var resultado = admissao.admitir(tenantId, dados.localizacaoId(), dados.chaveIdempotencia(), dados.convite());
        return responder(switch (resultado.resultado()) {
            case CRIADA -> HttpStatus.CREATED;
            case REPETIDA -> HttpStatus.OK;
            default -> HttpStatus.CONFLICT;
        }, resultado.operacaoId(), resultado.resultado().name());
    }

    @PostMapping("/{operacaoId}/ativacao")
    @PreAuthorize("hasAuthority('PLATAFORMA_TENANT_ATIVAR')")
    public ResponseEntity<ResultadoComando> ativar(@PathVariable @Positive long tenantId,
            @PathVariable @Positive long operacaoId) {
        var resultado = ativacao.ativar(tenantId, operacaoId);
        return responder(switch (resultado) {
            case ATIVADA, JA_ATIVADA -> HttpStatus.OK;
            case INELEGIVEL, PRONTIDAO_INCONCLUSIVA -> HttpStatus.CONFLICT;
        }, operacaoId, resultado.name());
    }

    @PostMapping("/{operacaoId}/reconciliacao")
    @PreAuthorize("hasAuthority('PLATAFORMA_TENANT_RECONCILIAR')")
    public ResponseEntity<ResultadoComando> reconciliar(@PathVariable @Positive long tenantId,
            @PathVariable @Positive long operacaoId, @RequestBody @Valid DadosReconciliacao dados) {
        var resultado = reconciliacao.reconciliarERetomar(tenantId, operacaoId, dados.geracaoEsperada(),
                dados.prazoObservacaoMillis(),
                dados.novoPrazoMillis());
        return responder(resultado == ReconciliacaoProvisionamentoTenantService.Resultado.RETOMADA
                ? HttpStatus.OK : HttpStatus.CONFLICT, operacaoId, resultado.name());
    }

    public record DadosReconciliacao(@NotNull @PositiveOrZero Long geracaoEsperada,
            @NotNull @Positive @Max(30000) Integer prazoObservacaoMillis,
            @NotNull @Positive @Max(86400000) Integer novoPrazoMillis) {
    }

    @PostMapping("/{operacaoId}/recuperacao-aceite")
    @PreAuthorize("hasAuthority('PLATAFORMA_TENANT_RECONCILIAR')")
    public ResponseEntity<ResultadoComando> recuperarAceite(@PathVariable @Positive long tenantId,
            @PathVariable @Positive long operacaoId, @RequestBody @Valid DadosRecuperacaoAceite dados) {
        var porta = resgate.getIfAvailable();
        boolean confirmado = porta != null
                && porta.reconciliarAceite(tenantId, operacaoId, dados.subdominio(), dados.geracaoEsperada());
        return responder(confirmado ? HttpStatus.OK : HttpStatus.CONFLICT, operacaoId,
                confirmado ? "ACEITE_CONFIRMADO" : "ACEITE_NAO_CONFIRMADO");
    }

    public record DadosRecuperacaoAceite(@NotNull @Size(min = 1, max = 63) String subdominio,
            @NotNull @PositiveOrZero Long geracaoEsperada) {
    }

    private static ResponseEntity<ResultadoComando> responder(HttpStatus status, Long operacao, String resultado) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ResultadoComando(operacao, resultado));
    }

    public record DadosAdmissao(@NotNull @Positive @IdentificadorJson Long localizacaoId, @NotNull UUID chaveIdempotencia,
            @NotNull @Valid ConviteOrganizacaoRecord convite) {
        @Override
        public String toString() {
            return "DadosAdmissao[conteudo=REDACTED]";
        }
    }

    public record ResultadoComando(@IdentificadorJson Long operacaoId, String resultado) {
    }
}
