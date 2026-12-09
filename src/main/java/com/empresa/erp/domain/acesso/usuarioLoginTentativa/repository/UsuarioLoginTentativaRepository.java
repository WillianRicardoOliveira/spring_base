package com.empresa.erp.domain.acesso.usuarioLoginTentativa.repository;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.domain.acesso.usuarioLoginTentativa.model.UsuarioLoginTentativaModel;
import com.empresa.erp.domain.base.model.StatusEnum;

import jakarta.persistence.LockModeType;

public interface UsuarioLoginTentativaRepository extends JpaRepository<UsuarioLoginTentativaModel, Long> {

    Optional<UsuarioLoginTentativaModel> findByEmailIgnoreCaseAndStatus(
            String email,
            StatusEnum status
    );

    /**
     * Reserva uma vaga para o e-mail já normalizado. O chamador só deve iniciar
     * a verificação da senha depois do retorno e fora de qualquer transação.
     */
    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    default Optional<UUID> reservarTentativa(String email, int limiteFalhas, int vigenciaMillis) {
        if (!ReservaLogin.emailValido(email) || limiteFalhas <= 0 || vigenciaMillis <= 0) {
            return Optional.empty();
        }

        StatusEnum ativo = StatusEnum.ATIVO;
        garantirContador(email, ativo.ordinal());
        var contador = bloquearContador(email).orElseThrow();
        long id = contador.getId();
        excluirReservasVencidas(id);
        if (!ReservaLogin.permiteReserva(contador)
                || contarReservasValidas(id) >= ReservaLogin.capacidade(contador, limiteFalhas)) {
            return Optional.empty();
        }

        UUID reserva = UUID.randomUUID();
        if (inserirReserva(ReservaLogin.binario(reserva), id, vigenciaMillis * 1_000L) != 1) {
            throw new IllegalStateException("Nao foi possivel registrar a reserva de login.");
        }
        return Optional.of(reserva);
    }

    /**
     * Consome uma reserva ainda válida uma única vez. No sucesso, true
     * significa que a autenticação pode prosseguir após o commit.
     */
    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.REQUIRES_NEW)
    default boolean consumirTentativa(String email, UUID reserva, ResultadoTentativa resultado,
            int limiteFalhas, int minutosBloqueio) {
        if (!ReservaLogin.emailValido(email) || reserva == null || resultado == null
                || limiteFalhas <= 0 || minutosBloqueio <= 0) {
            return false;
        }

        var contador = bloquearContador(email).orElse(null);
        if (contador == null || contador.getStatus() != StatusEnum.ATIVO
                || excluirReservaValida(ReservaLogin.binario(reserva), contador.getId()) != 1) {
            return false;
        }
        return ReservaLogin.aplicarResultado(contador, resultado, limiteFalhas, minutosBloqueio);
    }

    @Modifying
    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.MANDATORY)
    @Query(value = ReservaLogin.GARANTIR_CONTADOR, nativeQuery = true)
    int garantirContador(@Param("email") String email, @Param("ativo") int ativo);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.MANDATORY)
    @Query(ReservaLogin.BLOQUEAR_CONTADOR)
    Optional<UsuarioLoginTentativaModel> bloquearContador(@Param("email") String email);

    @Modifying
    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.MANDATORY)
    @Query(value = ReservaLogin.EXCLUIR_VENCIDAS, nativeQuery = true)
    int excluirReservasVencidas(@Param("idTentativa") long idTentativa);

    /**
     * Remove até 256 reservas vencidas, sem adquirir o bloqueio do contador.
     * A ordem por expiração e ID segue o índice global da tabela de reservas.
     */
    @Modifying
    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    @Query(value = ReservaLogin.EXCLUIR_LOTE_VENCIDAS, nativeQuery = true)
    int excluirLoteReservasVencidas();

    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.MANDATORY)
    @Query(value = ReservaLogin.CONTAR_VALIDAS, nativeQuery = true)
    long contarReservasValidas(@Param("idTentativa") long idTentativa);

    @Modifying
    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.MANDATORY)
    @Query(value = ReservaLogin.INSERIR_RESERVA, nativeQuery = true)
    int inserirReserva(@Param("reserva") byte[] reserva, @Param("idTentativa") long idTentativa,
            @Param("vigenciaMicros") long vigenciaMicros);

    @Modifying
    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.MANDATORY)
    @Query(value = ReservaLogin.EXCLUIR_VALIDA, nativeQuery = true)
    int excluirReservaValida(@Param("reserva") byte[] reserva, @Param("idTentativa") long idTentativa);

    enum ResultadoTentativa {
        SUCESSO,
        FALHA_CREDENCIAL,
        ABANDONADA
    }

    /**
     * SQL e regras comuns às duas unidades. As consultas são executadas pelo
     * repositório e pelo gerenciador de transações da unidade selecionada.
     */
    final class ReservaLogin {

        public static final String GARANTIR_CONTADOR = """
                INSERT INTO usuario_login_tentativa (email, quantidade_falhas, status, criado_em)
                VALUES (:email, 0, :ativo, CURRENT_TIMESTAMP)
                ON DUPLICATE KEY UPDATE id = id
                """;
        public static final String BLOQUEAR_CONTADOR = """
                select tentativa from UsuarioLoginTentativaModel tentativa
                where tentativa.email = :email
                """;
        public static final String EXCLUIR_VENCIDAS = """
                DELETE FROM usuario_login_tentativa_reserva
                WHERE id_tentativa = :idTentativa AND expira_em <= UTC_TIMESTAMP(6)
                """;
        public static final String EXCLUIR_LOTE_VENCIDAS = """
                DELETE FROM usuario_login_tentativa_reserva
                WHERE expira_em <= UTC_TIMESTAMP(6)
                ORDER BY expira_em, id
                LIMIT 256
                """;
        public static final String CONTAR_VALIDAS = """
                SELECT COUNT(*) FROM usuario_login_tentativa_reserva
                WHERE id_tentativa = :idTentativa AND expira_em > UTC_TIMESTAMP(6)
                """;
        public static final String INSERIR_RESERVA = """
                INSERT INTO usuario_login_tentativa_reserva (id, id_tentativa, expira_em)
                VALUES (:reserva, :idTentativa, TIMESTAMPADD(MICROSECOND, :vigenciaMicros, UTC_TIMESTAMP(6)))
                """;
        public static final String EXCLUIR_VALIDA = """
                DELETE FROM usuario_login_tentativa_reserva
                WHERE id = :reserva AND id_tentativa = :idTentativa AND expira_em > UTC_TIMESTAMP(6)
                """;

        private ReservaLogin() {
        }

        public static boolean emailValido(String email) {
            return email != null && !email.isBlank() && email.codePointCount(0, email.length()) <= 100;
        }

        public static boolean permiteReserva(UsuarioLoginTentativaModel contador) {
            return contador.getStatus() == StatusEnum.ATIVO && !contador.estaBloqueado()
                    && contador.getQuantidadeFalhas() != null && contador.getQuantidadeFalhas() >= 0;
        }

        public static int capacidade(UsuarioLoginTentativaModel contador, int limiteFalhas) {
            // Depois de expirar o bloqueio, apenas uma tentativa de retomada.
            return Math.max(1, limiteFalhas - contador.getQuantidadeFalhas());
        }

        public static byte[] binario(UUID reserva) {
            return ByteBuffer.allocate(16).putLong(reserva.getMostSignificantBits())
                    .putLong(reserva.getLeastSignificantBits()).array();
        }

        public static boolean aplicarResultado(UsuarioLoginTentativaModel contador,
                ResultadoTentativa resultado, int limiteFalhas, int minutosBloqueio) {
            return switch (resultado) {
                case ABANDONADA -> true;
                case FALHA_CREDENCIAL -> {
                    contador.registrarFalha(limiteFalhas, minutosBloqueio);
                    yield true;
                }
                case SUCESSO -> {
                    if (contador.estaBloqueado()) {
                        yield false;
                    }
                    contador.limparFalhas();
                    yield true;
                }
            };
        }
    }
}
