package com.empresa.erp.domain.cadastro.unidademedida.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;

/**
 * Acesso à persistência de Unidades de Medida.
 *
 * <p>O fluxo de associação utiliza a consulta restrita por organização e
 * situação; as regras de elegibilidade são aplicadas pelo serviço.</p>
 */
public interface UnidadeMedidaRepository extends JpaRepository<UnidadeMedidaModel, Long> {

    /**
     * Consulta uma unidade que corresponda simultaneamente aos critérios informados.
     *
     * @param id identificador da unidade
     * @param idOrganizacao identificador da organização
     * @param status situação exigida na consulta
     * @return unidade correspondente ou {@link Optional#empty()} quando não encontrada
     */
    Optional<UnidadeMedidaModel> findByIdAndOrganizacaoIdAndStatus(
            Long id, Long idOrganizacao, StatusEnum status);

    /**
     * Consulta as unidades da organização e situação informadas,
     * ordenadas por código.
     *
     * @param idOrganizacao identificador da organização
     * @param status situação exigida
     * @return unidades correspondentes, ordenadas por código
     */
    List<UnidadeMedidaModel> findAllByOrganizacaoIdAndStatusOrderByCodigoAsc(
            Long idOrganizacao, StatusEnum status);
}
