package com.empresa.erp.domain.plataforma.tenant.service;

import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.UUID;

import org.springframework.core.env.Environment;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import jakarta.validation.Validator;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.domain.plataforma.organizacao.convite.record.ConviteOrganizacaoRecord;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository.Admissao;

/**
 * Admite uma solicitação autenticada da plataforma no catálogo central.
 * O registro precede qualquer efeito externo e não habilita acesso empresarial.
 */
@Service
public class AdmissaoProvisionamentoTenantService {

    public static final String AUTORIDADE_ADMISSAO = "PLATAFORMA_TENANT_PROVISIONAR";
    private static final String PRAZO_INICIAL = "app.tenant.provisionamento.prazo-inicial";

    private final ContextoOrigemPersistencia contextoOrigem;
    private final OperacaoProvisionamentoTenantPlataformaRepository operacoes;
    private final Environment ambiente;
    private final Validator validador;

    public AdmissaoProvisionamentoTenantService(ContextoOrigemPersistencia contextoOrigem,
            OperacaoProvisionamentoTenantPlataformaRepository operacoes, Environment ambiente, Validator validador) {
        this.contextoOrigem = contextoOrigem;
        this.operacoes = operacoes;
        this.ambiente = ambiente;
        this.validador = validador;
    }

    public Admissao admitir(long tenantId, long localizacaoId, UUID chaveIdempotencia,
            ConviteOrganizacaoRecord convite) {
        long solicitante = solicitanteAutorizado();
        if (tenantId <= 0 || localizacaoId <= 0 || chaveIdempotencia == null) {
            throw new ValidacaoException("Dados da solicitacao de provisionamento invalidos.");
        }

        if (convite == null || !validador.validate(convite).isEmpty()) {
            throw new ValidacaoException("Dados do convite inicial invalidos.");
        }
        var autorizado = new ConviteOrganizacaoRecord(convite.nomeOrganizacao().strip().replaceAll("\\s+", " "),
                convite.emailAdministrador().strip().toLowerCase(Locale.ROOT));
        if (!validador.validate(autorizado).isEmpty()) {
            throw new ValidacaoException("Dados do convite inicial invalidos.");
        }
        Admissao admissao = operacoes.criarIdempotente(tenantId, localizacaoId, chaveIdempotencia,
                solicitante, prazoInicialMillis(), autorizado);

        return switch (admissao.resultado()) {
            case CRIADA, REPETIDA, CHAVE_EM_CONFLITO, OPERACAO_ABERTA -> admissao;
            case CATALOGO_INELEGIVEL -> throw new ValidacaoException("Tenant ou localizacao inelegivel para provisionamento.");
            case SOLICITANTE_INATIVO -> throw acessoNegado();
        };
    }

    private long solicitanteAutorizado() {
        var autenticacao = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacao == null || !autenticacao.isAuthenticated()
                || !(autenticacao.getPrincipal() instanceof UsuarioAutenticado usuario)
                || usuario.getId() == null || usuario.getId() <= 0 || !usuario.isEnabled()
                || contextoOrigem.getOrigem() != Origem.PLATAFORMA
                || autenticacao.getAuthorities().stream()
                        .noneMatch(autoridade -> AUTORIDADE_ADMISSAO.equals(autoridade.getAuthority()))) {
            throw acessoNegado();
        }
        return usuario.getId();
    }

    private int prazoInicialMillis() {
        String configurado = ambiente.getProperty(PRAZO_INICIAL);
        if (configurado == null || configurado.isBlank()) {
            throw prazoInvalido();
        }
        try {
            Duration prazo = Duration.parse(configurado);
            long millis = prazo.toMillis();
            if (millis <= 0 || millis > Integer.MAX_VALUE || !prazo.equals(Duration.ofMillis(millis))) {
                throw prazoInvalido();
            }
            return (int) millis;
        } catch (DateTimeParseException | ArithmeticException falha) {
            throw prazoInvalido();
        }
    }

    private static AccessDeniedException acessoNegado() {
        return new AccessDeniedException("Solicitante nao autorizado para provisionamento.");
    }

    private static IllegalStateException prazoInvalido() {
        return new IllegalStateException("O prazo inicial do provisionamento deve ser configurado em ISO-8601, com precisao de milissegundos.");
    }
}
