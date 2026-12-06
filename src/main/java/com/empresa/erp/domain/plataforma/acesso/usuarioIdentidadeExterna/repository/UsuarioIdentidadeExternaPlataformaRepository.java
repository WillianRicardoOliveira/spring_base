package com.empresa.erp.domain.plataforma.acesso.usuarioIdentidadeExterna.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;

import jakarta.persistence.LockModeType;

/**
 * Operações de identidade externa exclusivas da unidade central.
 */
@Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
public interface UsuarioIdentidadeExternaPlataformaRepository
        extends Repository<UsuarioIdentidadeExternaModel, Long> {

    /**
     * Localiza o vínculo ativo de um usuário ativo e o bloqueia até o fim
     * da transação que coordena a emissão da sessão.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select vinculo from UsuarioIdentidadeExternaModel vinculo
            where vinculo.issuer = :issuer
              and vinculo.subject = :subject
              and vinculo.revogadoEm is null
              and exists (
                  select usuario.id from UsuarioModel usuario
                  where usuario.id = vinculo.idUsuario
                    and usuario.status = com.empresa.erp.domain.base.model.StatusEnum.ATIVO
              )
            """)
    Optional<UsuarioIdentidadeExternaModel> buscarAtivoParaEmissao(
            @Param("issuer") byte[] issuer,
            @Param("subject") byte[] subject
    );

    /**
     * Bloqueia o vínculo pelo par local para renovação ou revogação.
     * A renovação deve verificar vínculo e usuário ativos na transação.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<UsuarioIdentidadeExternaModel> findByIdAndIdUsuario(Long id, Long idUsuario);

    /**
     * Persiste um novo vínculo. A revogação altera a entidade gerenciada
     * recuperada sob bloqueio, na própria transação.
     */
    <S extends UsuarioIdentidadeExternaModel> S save(S vinculo);
}
