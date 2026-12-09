package com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.service;

import java.time.Instant;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;
import com.empresa.erp.domain.acesso.usuarioSessao.model.UsuarioSessaoModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

/**
 * Revoga o vínculo do próprio usuário autenticado e as sessões dele derivadas.
 * Operações sobre vínculos de terceiros exigem um fluxo administrativo próprio.
 */
@Service
public class RevogacaoIdentidadeExternaService {

    private static final String MOTIVO = "VINCULO_EXTERNO_REVOGADO_PELO_TITULAR";

    private final ContextoOrigemPersistencia contextoOrigem;
    private final UsuarioLogadoService usuarioLogado;
    private final TransactionTemplate plataforma;
    private final TransactionTemplate tenant;

    @org.springframework.beans.factory.annotation.Value("${app.tenant.diario.identidades-habilitadas:false}")
    private boolean diarioHabilitado;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empresa.erp.domain.usuario.service.DiarioSegurancaContaTenant diario;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empresa.erp.core.tenant.contexto.ContextoTenant contextoTenant;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager entityManagerPlataforma;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManagerTenant;

    public RevogacaoIdentidadeExternaService(
            ContextoOrigemPersistencia contextoOrigem,
            UsuarioLogadoService usuarioLogado,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager transacoesPlataforma,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager transacoesTenant
    ) {
        this.contextoOrigem = contextoOrigem;
        this.usuarioLogado = usuarioLogado;
        plataforma = new TransactionTemplate(transacoesPlataforma);
        tenant = new TransactionTemplate(transacoesTenant);
    }

    public void revogarProprioVinculo(Long idVinculo) {
        var origem = contextoOrigem.getOrigem();
        Long ator = usuarioLogado.getId();
        if (ator == null || ator <= 0L || idVinculo == null || idVinculo <= 0L) {
            throw acessoNegado();
        }

        if (origem == ContextoOrigemPersistencia.Origem.TENANT && diarioHabilitado) {
            revogarComDiario(ator, idVinculo);
            return;
        }

        TransactionTemplate transacao = switch (origem) {
            case PLATAFORMA -> plataforma;
            case TENANT -> tenant;
        };
        EntityManager entityManager = switch (origem) {
            case PLATAFORMA -> entityManagerPlataforma;
            case TENANT -> entityManagerTenant;
        };

        transacao.executeWithoutResult(status -> revogarNaUnidade(entityManager, ator, idVinculo, null));
    }

    private void revogarComDiario(long ator, long idVinculo) {
        if (diario == null || contextoTenant == null
                || org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                || org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            throw acessoNegado();
        }
        long idTenant = contextoTenant.getIdTenant();
        var observado = tenant.execute(status -> buscarVinculo(entityManagerTenant, ator, idVinculo, false));
        if (observado == null || observado.getRevisaoSeguranca() == null) {
            throw acessoNegado();
        }
        if (!observado.estaAtivo()) {
            return;
        }
        long revisao = observado.getRevisaoSeguranca();
        var evento = EvidenciaRevogacaoIdentidadeExterna.intencao(idTenant, idVinculo, ator, revisao);
        diario.executar(evento, () -> {
            if (contextoOrigem.getOrigem() != ContextoOrigemPersistencia.Origem.TENANT
                    || contextoTenant.getIdTenant() != idTenant || !Long.valueOf(ator).equals(usuarioLogado.getId())) {
                throw acessoNegado();
            }
            var vinculo = revogarNaUnidade(entityManagerTenant, ator, idVinculo, revisao);
            entityManagerTenant.flush();
            Number resultante = (Number) entityManagerTenant.createNativeQuery("""
                    SELECT revisao_seguranca FROM usuario_identidade_externa
                    WHERE id = :id AND id_usuario = :ator AND revogado_em IS NOT NULL
                    """).setParameter("id", vinculo.getId()).setParameter("ator", ator).getSingleResultOrNull();
            if (resultante == null || resultante.longValue() != Math.incrementExact(revisao)) {
                throw acessoNegado();
            }
            return EvidenciaRevogacaoIdentidadeExterna.comprovante(evento);
        });
    }

    private static UsuarioIdentidadeExternaModel buscarVinculo(EntityManager em, long ator, long id, boolean bloquear) {
        var consulta = em.createQuery("""
                select vinculo from UsuarioIdentidadeExternaModel vinculo
                where vinculo.id = :id and vinculo.idUsuario = :ator
                """, UsuarioIdentidadeExternaModel.class).setParameter("id", id).setParameter("ator", ator);
        if (bloquear) {
            consulta.setLockMode(LockModeType.PESSIMISTIC_WRITE);
        }
        return consulta.getSingleResultOrNull();
    }

    private static UsuarioIdentidadeExternaModel revogarNaUnidade(EntityManager em, long ator, long id, Long revisao) {
        var vinculo = buscarVinculo(em, ator, id, true);
        if (vinculo == null || (revisao != null
                && (!vinculo.estaAtivo() || !revisao.equals(vinculo.getRevisaoSeguranca())))) {
            throw acessoNegado();
        }
        var usuario = em.find(UsuarioModel.class, ator);
        if (usuario == null) {
            throw acessoNegado();
        }
        em.refresh(usuario, LockModeType.PESSIMISTIC_WRITE);
        if (!usuario.isEnabled()) {
            throw acessoNegado();
        }
        if (vinculo.estaAtivo()) {
            var sessoes = em.createQuery("""
                    select sessao from UsuarioSessaoModel sessao
                    where sessao.idVinculoExterno = :vinculo and sessao.usuario.id = :ator
                      and sessao.status = :ativo
                    order by sessao.id
                    """, UsuarioSessaoModel.class).setParameter("vinculo", id).setParameter("ator", ator)
                    .setParameter("ativo", StatusEnum.ATIVO).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
            vinculo.revogar(ator, MOTIVO, Instant.now());
            sessoes.forEach(sessao -> sessao.revogar(ator, MOTIVO));
        }
        return vinculo;
    }

    private static AccessDeniedException acessoNegado() {
        return new AccessDeniedException("Revogacao do vinculo nao autorizada.");
    }
}
