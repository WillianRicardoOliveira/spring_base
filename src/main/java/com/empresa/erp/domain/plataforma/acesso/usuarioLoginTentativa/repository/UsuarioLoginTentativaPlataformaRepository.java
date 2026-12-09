package com.empresa.erp.domain.plataforma.acesso.usuarioLoginTentativa.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.domain.acesso.usuarioLoginTentativa.model.UsuarioLoginTentativaModel;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.repository.UsuarioLoginTentativaRepository.ReservaLogin;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.repository.UsuarioLoginTentativaRepository.ResultadoTentativa;
import com.empresa.erp.domain.base.model.StatusEnum;

import jakarta.persistence.LockModeType;

/**
 * Contadores e reservas de login exclusivos da persistência central.
 */
public interface UsuarioLoginTentativaPlataformaRepository
        extends Repository<UsuarioLoginTentativaModel, Long> {

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true)
    Optional<UsuarioLoginTentativaModel> findByEmailIgnoreCaseAndStatus(String email, StatusEnum status);

    /**
     * Reserva uma vaga para o e-mail já normalizado. O chamador só deve iniciar
     * a verificação da senha depois do retorno e fora de qualquer transação.
     */
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW,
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
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW)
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
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    @Query(value = ReservaLogin.GARANTIR_CONTADOR, nativeQuery = true)
    int garantirContador(@Param("email") String email, @Param("ativo") int ativo);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    @Query(ReservaLogin.BLOQUEAR_CONTADOR)
    Optional<UsuarioLoginTentativaModel> bloquearContador(@Param("email") String email);

    @Modifying
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    @Query(value = ReservaLogin.EXCLUIR_VENCIDAS, nativeQuery = true)
    int excluirReservasVencidas(@Param("idTentativa") long idTentativa);

    /**
     * Remove até 256 reservas vencidas, sem adquirir o bloqueio do contador.
     * A ordem por expiração e ID segue o índice global da tabela de reservas.
     */
    @Modifying
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    @Query(value = ReservaLogin.EXCLUIR_LOTE_VENCIDAS, nativeQuery = true)
    int excluirLoteReservasVencidas();

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    @Query(value = ReservaLogin.CONTAR_VALIDAS, nativeQuery = true)
    long contarReservasValidas(@Param("idTentativa") long idTentativa);

    @Modifying
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    @Query(value = ReservaLogin.INSERIR_RESERVA, nativeQuery = true)
    int inserirReserva(@Param("reserva") byte[] reserva, @Param("idTentativa") long idTentativa,
            @Param("vigenciaMicros") long vigenciaMicros);

    @Modifying
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    @Query(value = ReservaLogin.EXCLUIR_VALIDA, nativeQuery = true)
    int excluirReservaValida(@Param("reserva") byte[] reserva, @Param("idTentativa") long idTentativa);
}
