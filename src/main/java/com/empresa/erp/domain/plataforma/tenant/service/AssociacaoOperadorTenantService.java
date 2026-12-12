package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class AssociacaoOperadorTenantService {

    private final ContextoOrigemPersistencia origem;
    private final AuditoriaAutoridadesTenant auditoria;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public AssociacaoOperadorTenantService(ContextoOrigemPersistencia origem, AuditoriaAutoridadesTenant auditoria) {
        this.origem = origem;
        this.auditoria = auditoria;
    }

    @Transactional(transactionManager = "plataformaTransactionManager")
    public Resultado associar(long perfil, long usuario) {
        return associar(central, perfil, usuario);
    }

    Resultado associar(EntityManager central, long perfil, long usuario) {
        long ator = OperadorCatalogoTenant.exigir(origem, central, AtribuicaoAutoridadeTenantService.AUTORIDADE);
        if (perfil <= 0 || usuario <= 0 || usuario == ator) {
            return Resultado.INELEGIVEL;
        }

        // Serializa atribuições entre perfis distintos para o mesmo operador.
        if (central.createNativeQuery("SELECT id FROM usuario WHERE id = :usuario AND status = 0 FOR UPDATE")
                .setParameter("usuario", usuario).getSingleResultOrNull() == null
                || central.createNativeQuery("""
                        SELECT id FROM perfil_plataforma
                        WHERE id = :perfil AND status = 0 AND tipo_sistema IS NULL FOR UPDATE
                        """).setParameter("perfil", perfil).getSingleResultOrNull() == null) {
            return Resultado.INELEGIVEL;
        }

        var ativo = central.createNativeQuery("""
                SELECT vinculo.status, auditoria.usuario_id
                FROM usuario_perfil_plataforma vinculo
                LEFT JOIN tenant_associacao_operador auditoria ON auditoria.usuario_id = vinculo.id_usuario
                    AND auditoria.perfil_id = vinculo.id_perfil_plataforma
                WHERE vinculo.id_usuario = :usuario AND vinculo.id_perfil_plataforma = :perfil
                """ + (central == this.central ? "FOR UPDATE" : "FOR UPDATE OF vinculo FOR SHARE OF auditoria")).setParameter("usuario", usuario).setParameter("perfil", perfil).getSingleResultOrNull();

        var permissoes = central.createNativeQuery("""
                SELECT permissao.chave, permissao.status, permissao.sistema, permissao.escopo,
                       acesso.status, auditoria.perfil_id
                FROM perfil_plataforma_permissao acesso
                JOIN permissao ON permissao.id = acesso.id_permissao
                LEFT JOIN tenant_atribuicao_autoridade auditoria ON auditoria.perfil_id = acesso.id_perfil_plataforma
                    AND auditoria.permissao_id = acesso.id_permissao
                WHERE acesso.id_perfil_plataforma = :perfil FOR SHARE
                """).setParameter("perfil", perfil).getResultList();
        if (permissoes.size() != 1 || !(permissoes.get(0) instanceof Object[] p)
                || !(p[0] instanceof String chave)
                || !AtribuicaoAutoridadeTenantService.AutoridadeOperacional.aceitaChave(chave)
                || ((Number) p[1]).intValue() != 0 || !Boolean.TRUE.equals(p[2]) || !"PLATAFORMA".equals(p[3])
                || ((Number) p[4]).intValue() != 0 || p[5] == null) {
            return Resultado.INELEGIVEL;
        }

        if (!central.createNativeQuery("""
                SELECT vinculo.id FROM usuario_perfil_plataforma vinculo
                JOIN perfil_plataforma perfil ON perfil.id = vinculo.id_perfil_plataforma AND perfil.status = 0
                JOIN perfil_plataforma_permissao acesso ON acesso.id_perfil_plataforma = perfil.id AND acesso.status = 0
                JOIN permissao ON permissao.id = acesso.id_permissao AND permissao.status = 0
                WHERE vinculo.id_usuario = :usuario AND vinculo.status = 0 AND perfil.id <> :perfil
                  AND permissao.chave IN ('PLATAFORMA_TENANT_PROVISIONAR', 'PLATAFORMA_TENANT_RECONCILIAR',
                      'PLATAFORMA_TENANT_ATIVAR', 'PLATAFORMA_TENANT_ATRIBUIR_AUTORIDADE',
                      'PLATAFORMA_TENANT_SUSPENDER', 'PLATAFORMA_TENANT_REATIVAR', :cadastroServidor)
                FOR SHARE
                """).setParameter("usuario", usuario).setParameter("perfil", perfil)
                .setParameter("cadastroServidor", CadastroServidorBancoPlataformaService.AUTORIDADE)
                .getResultList().isEmpty()) {
            return Resultado.INELEGIVEL;
        }
        if (ativo instanceof Object[] anterior) {
            return ((Number) anterior[0]).intValue() == 0 && anterior[1] != null
                    ? Resultado.JA_ASSOCIADO : Resultado.INELEGIVEL;
        }
        if (central.createNativeQuery("""
                INSERT INTO usuario_perfil_plataforma
                    (id_usuario, id_perfil_plataforma, status, criado_em, criado_por)
                VALUES (:usuario, :perfil, 0, UTC_TIMESTAMP(), :ator)
                """).setParameter("usuario", usuario).setParameter("perfil", perfil).setParameter("ator", ator)
                .executeUpdate() != 1) {
            throw new IllegalStateException("Alteração de vínculo não confirmada.");
        }
        auditoria.associacao(central, perfil, usuario, ator);
        return Resultado.ASSOCIADO;
    }

    @Transactional(transactionManager = "plataformaTransactionManager")
    public ResultadoRetirada retirar(long perfil, long usuario) {
        long ator = OperadorCatalogoTenant.exigir(origem, central, AtribuicaoAutoridadeTenantService.AUTORIDADE);
        if (perfil <= 0 || usuario <= 0
                || central.createNativeQuery("SELECT id FROM usuario WHERE id = :usuario FOR UPDATE")
                        .setParameter("usuario", usuario).getSingleResultOrNull() == null
                || central.createNativeQuery("""
                        SELECT id FROM perfil_plataforma WHERE id = :perfil AND tipo_sistema IS NULL FOR UPDATE
                        """).setParameter("perfil", perfil).getSingleResultOrNull() == null) {
            return ResultadoRetirada.INELEGIVEL;
        }
        var vinculo = (Object[]) central.createNativeQuery("""
                SELECT membro.status, retirada.usuario_id
                FROM usuario_perfil_plataforma membro
                JOIN tenant_associacao_operador associacao ON associacao.usuario_id = membro.id_usuario
                    AND associacao.perfil_id = membro.id_perfil_plataforma
                LEFT JOIN tenant_retirada_operador retirada ON retirada.usuario_id = membro.id_usuario
                    AND retirada.perfil_id = membro.id_perfil_plataforma
                WHERE membro.id_usuario = :usuario AND membro.id_perfil_plataforma = :perfil
                FOR UPDATE
                """).setParameter("usuario", usuario).setParameter("perfil", perfil).getSingleResultOrNull();
        if (vinculo == null) {
            return ResultadoRetirada.INELEGIVEL;
        }
        if (vinculo[1] != null) {
            return ((Number) vinculo[0]).intValue() == 1
                    ? ResultadoRetirada.JA_RETIRADO : ResultadoRetirada.INELEGIVEL;
        }
        if (((Number) vinculo[0]).intValue() != 0) {
            return ResultadoRetirada.INELEGIVEL;
        }
        if (central.createNativeQuery("""
                UPDATE usuario_perfil_plataforma
                SET status = 1, atualizado_em = UTC_TIMESTAMP(), atualizado_por = :ator
                WHERE id_usuario = :usuario AND id_perfil_plataforma = :perfil AND status = 0
                """).setParameter("usuario", usuario).setParameter("perfil", perfil).setParameter("ator", ator)
                .executeUpdate() != 1) {
            throw new IllegalStateException("Alteracao de vinculo nao confirmada.");
        }
        auditoria.retirada(perfil, usuario, ator);
        return ResultadoRetirada.RETIRADO;
    }

    public enum ResultadoRetirada {
        RETIRADO, JA_RETIRADO, INELEGIVEL
    }


    public enum Resultado {
        ASSOCIADO, JA_ASSOCIADO, INELEGIVEL
    }
}
