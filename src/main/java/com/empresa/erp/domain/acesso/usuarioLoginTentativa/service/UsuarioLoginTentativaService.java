package com.empresa.erp.domain.acesso.usuarioLoginTentativa.service;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.model.UsuarioLoginTentativaModel;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.repository.UsuarioLoginTentativaRepository;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.repository.UsuarioLoginTentativaRepository.ResultadoTentativa;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.plataforma.acesso.usuarioLoginTentativa.repository.UsuarioLoginTentativaPlataformaRepository;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

@Service
public class UsuarioLoginTentativaService {

    private static final Logger LOGGER = LoggerFactory.getLogger(UsuarioLoginTentativaService.class);
    private static final int VIGENCIA_PADRAO_MS = 30_000;
    private static final int LIMITE_MINIMO_FALHAS = 3;
    private static final int MINUTOS_MINIMO_BLOQUEIO = 1;

    private final UsuarioLoginTentativaRepository repository;
    private final UsuarioLoginTentativaPlataformaRepository repositoryPlataforma;
    private final ContextoOrigemPersistencia contextoOrigem;
    private final TransactionTemplate leituraPlataforma;
    private final TransactionTemplate leituraTenant;
    private final TransactionTemplate escritaPlataforma;
    private final TransactionTemplate escritaTenant;

    @Autowired
    private ContextoTenant contextoTenant;

    @Value("${app.security.login.reservation-ttl-ms:" + VIGENCIA_PADRAO_MS + "}")
    private int vigenciaReservaMs = VIGENCIA_PADRAO_MS;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager entityManagerPlataforma;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManagerTenant;

    @Value("${app.security.login.max-failed-attempts}")
    private Integer maxFailedAttempts;

    @Value("${app.security.login.lock-minutes}")
    private Integer lockMinutes;

    public UsuarioLoginTentativaService(
            UsuarioLoginTentativaRepository repository,
            UsuarioLoginTentativaPlataformaRepository repositoryPlataforma,
            ContextoOrigemPersistencia contextoOrigem,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager plataforma,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager tenant
    ) {
        this.repository = repository;
        this.repositoryPlataforma = repositoryPlataforma;
        this.contextoOrigem = contextoOrigem;
        leituraPlataforma = new TransactionTemplate(plataforma);
        leituraTenant = new TransactionTemplate(tenant);
        escritaPlataforma = new TransactionTemplate(plataforma);
        escritaTenant = new TransactionTemplate(tenant);
        leituraPlataforma.setReadOnly(true);
        leituraTenant.setReadOnly(true);
    }

    @PostConstruct
    void validarConfiguracao() {
        if (vigenciaReservaMs <= 0) {
            throw new IllegalStateException("O prazo da reserva de login deve ser positivo.");
        }

        if (maxFailedAttempts == null || maxFailedAttempts < LIMITE_MINIMO_FALHAS) {
            throw new IllegalStateException(
                    "app.security.login.max-failed-attempts deve ser configurado com no minimo 3"
            );
        }

        if (lockMinutes == null || lockMinutes < MINUTOS_MINIMO_BLOQUEIO) {
            throw new IllegalStateException(
                    "app.security.login.lock-minutes deve ser configurado com no minimo 1"
            );
        }
    }

    /**
     * Reserva uma vaga na unidade em contexto antes da verificação da senha.
     */
    public Reserva reservar(String email) {
        Origem origem = contextoOrigem.getOrigem();
        Long tenant = idTenant(origem);
        exigirSemTransacao();
        if (!StringUtils.hasText(email)) {
            throw credenciaisInvalidas();
        }

        String emailNormalizado = normalizarEmail(email);
        var id = acessarReserva(() -> switch (origem) {
            case PLATAFORMA -> repositoryPlataforma.reservarTentativa(
                    emailNormalizado, maxFailedAttempts, vigenciaReservaMs);
            case TENANT -> repository.reservarTentativa(
                    emailNormalizado, maxFailedAttempts, vigenciaReservaMs);
        });
        return new Reserva(emailNormalizado, id.orElseThrow(UsuarioLoginTentativaService::credenciaisInvalidas),
                origem, tenant);
    }

    /** Confirma a verificação da credencial e consome a vaga antes da emissão da sessão. */
    public void confirmarSucesso(Reserva reserva) {
        if (!consumir(reserva, ResultadoTentativa.SUCESSO)) {
            throw credenciaisInvalidas();
        }
    }

    public void registrarCredencialInvalida(Reserva reserva) {
        consumir(reserva, ResultadoTentativa.FALHA_CREDENCIAL);
    }

    /**
     * Liberação de melhor esforço. A expiração recupera a vaga se a fonte
     * estiver indisponível. Uma falha aqui não deve substituir a falha original.
     */
    public void liberarReserva(Reserva reserva) {
        try {
            consumir(reserva, ResultadoTentativa.ABANDONADA);
        } catch (RuntimeException falha) {
            LOGGER.warn("Falha ao liberar reserva de login (tipo={}).",
                    falha.getClass().getSimpleName());
        }
    }

    /**
     * Remove um lote de reservas vencidas exclusivamente na plataforma.
     */
    public void limparReservasVencidasPlataforma() {
        exigirSemTransacao();
        repositoryPlataforma.excluirLoteReservasVencidas();
    }

    /**
     * Remove um lote de reservas vencidas no banco do tenant selecionado
     * pelo catálogo. O repositório encerra a transação antes de sair do contexto.
     */
    public void limparReservasVencidasTenant(Long idTenant) {
        contextoTenant.executarManutencao(idTenant, repository::excluirLoteReservasVencidas);
    }

    private boolean consumir(Reserva reserva, ResultadoTentativa resultado) {
        Origem origem = contextoOrigem.getOrigem();
        Long tenant = idTenant(origem);
        exigirSemTransacao();
        if (reserva == null || reserva.origem != origem || !Objects.equals(reserva.tenant, tenant)) {
            return false;
        }

        return acessarReserva(() -> switch (origem) {
            case PLATAFORMA -> repositoryPlataforma.consumirTentativa(
                    reserva.email, reserva.id, resultado, maxFailedAttempts, lockMinutes);
            case TENANT -> repository.consumirTentativa(
                    reserva.email, reserva.id, resultado, maxFailedAttempts, lockMinutes);
        });
    }

    private static <T> T acessarReserva(java.util.function.Supplier<T> operacao) {
        try {
            return operacao.get();
        } catch (DataAccessResourceFailureException | QueryTimeoutException | CannotCreateTransactionException falha) {
            throw new AuthenticationServiceException("Serviço de autenticação indisponível.");
        }
    }

    private Long idTenant(Origem origem) {
        return origem == Origem.TENANT ? contextoTenant.getIdTenant() : null;
    }

    private static void exigirSemTransacao() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalTransactionStateException("A operacao de reservas exige um fluxo sem transacao externa.");
        }
    }

    private static BadCredentialsException credenciaisInvalidas() {
        return new BadCredentialsException("Credenciais invalidas");
    }

    /**
     * Referência interna à reserva, vinculada à origem e ao tenant de emissão.
     */
    public static final class Reserva {
        private final String email;
        private final UUID id;
        private final Origem origem;
        private final Long tenant;

        private Reserva(String email, UUID id, Origem origem, Long tenant) {
            this.email = email;
            this.id = id;
            this.origem = origem;
            this.tenant = tenant;
        }

        @Override
        public String toString() {
            return "Reserva[conteudo=REDACTED]";
        }
    }


    public void validarLoginPermitido(String email) {
        Origem origem = contextoOrigem.getOrigem();
        if (!StringUtils.hasText(email)) {
            return;
        }

        String emailNormalizado = normalizarEmail(email);
        var transacao = switch (origem) {
            case PLATAFORMA -> leituraPlataforma;
            case TENANT -> leituraTenant;
        };
        transacao.executeWithoutResult(status -> {
            var tentativa = switch (origem) {
                case PLATAFORMA -> repositoryPlataforma.findByEmailIgnoreCaseAndStatus(
                        emailNormalizado, StatusEnum.ATIVO
                );
                case TENANT -> repository.findByEmailIgnoreCaseAndStatus(emailNormalizado, StatusEnum.ATIVO);
            };
            tentativa.ifPresent(this::validarBloqueio);
        });
    }

    public void registrarFalha(String email) {
        Origem origem = contextoOrigem.getOrigem();
        if (!StringUtils.hasText(email)) {
            return;
        }

        String emailNormalizado = normalizarEmail(email);
        transacaoEscrita(origem).executeWithoutResult(status -> {
            EntityManager entityManager = entityManager(origem);
            // A unicidade por e-mail serializa também a criação do primeiro contador.
            entityManager.createNativeQuery("""
                    INSERT INTO usuario_login_tentativa (email, quantidade_falhas, status, criado_em)
                    VALUES (:email, 0, :ativo, CURRENT_TIMESTAMP)
                    ON DUPLICATE KEY UPDATE id = id
                    """)
                    .setParameter("email", emailNormalizado)
                    .setParameter("ativo", StatusEnum.ATIVO.ordinal())
                    .executeUpdate();

            var tentativa = buscarParaAtualizacao(entityManager, emailNormalizado);
            if (tentativa == null || tentativa.getStatus() != StatusEnum.ATIVO) {
                throw loginBloqueado();
            }
            tentativa.registrarFalha(maxFailedAttempts, lockMinutes);
        });
    }

    public void registrarSucesso(String email) {
        Origem origem = contextoOrigem.getOrigem();
        if (!StringUtils.hasText(email)) {
            return;
        }

        String emailNormalizado = normalizarEmail(email);
        transacaoEscrita(origem).executeWithoutResult(status -> {
            var tentativa = buscarParaAtualizacao(entityManager(origem), emailNormalizado);
            if (tentativa != null && tentativa.getStatus() == StatusEnum.ATIVO) {
                // Uma falha concorrente pode ter bloqueado o login após a checagem inicial.
                validarBloqueio(tentativa);
                tentativa.limparFalhas();
            }
        });
    }

    private static UsuarioLoginTentativaModel buscarParaAtualizacao(EntityManager entityManager, String email) {
        return entityManager.createQuery("""
                select tentativa from UsuarioLoginTentativaModel tentativa
                where tentativa.email = :email
                """, UsuarioLoginTentativaModel.class)
                .setParameter("email", email)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getSingleResultOrNull();
    }

    private TransactionTemplate transacaoEscrita(Origem origem) {
        return switch (origem) {
            case PLATAFORMA -> escritaPlataforma;
            case TENANT -> escritaTenant;
        };
    }

    private EntityManager entityManager(Origem origem) {
        return switch (origem) {
            case PLATAFORMA -> entityManagerPlataforma;
            case TENANT -> entityManagerTenant;
        };
    }

    private void validarBloqueio(UsuarioLoginTentativaModel tentativa) {
        if (tentativa.estaBloqueado()) {
            throw loginBloqueado();
        }
    }

    private static ValidacaoException loginBloqueado() {
        return new ValidacaoException("Login temporariamente bloqueado. Tente novamente mais tarde.");
    }

    private static String normalizarEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
