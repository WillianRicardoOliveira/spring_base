package com.empresa.erp.domain.acesso.perfil.service;

import java.nio.ByteBuffer;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.acesso.perfilPermissao.service.PerfilPermissaoService;
import com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum;
import com.empresa.erp.domain.acesso.usuarioPerfil.repository.UsuarioPerfilRepository;
import com.empresa.erp.domain.acesso.usuarioPerfil.service.UsuarioPerfilService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
@ConditionalOnProperty(prefix = "app.tenant.diario", name = "perfis-habilitados", havingValue = "true")
public class RevogacaoPerfisTenantService {
    private final ContextoOrigemPersistencia origem;
    private final ContextoTenant tenant;
    private final ContextoOrganizacao organizacao;
    private final OrganizacaoRepository organizacoes;
    private final UsuarioPerfilRepository autoridades;
    private final PerfilService perfis;
    private final UsuarioPerfilService atribuicoes;
    private final PerfilPermissaoService permissoes;
    private final DiarioRevogacaoTenant diario;
    private final Assinador assinador;
    private final ObjectProvider<LeituraAutorizada> leitores;
    private final TransactionTemplate leitura;
    private final TransactionTemplate escrita;

    @PersistenceContext(unitName = "tenant")
    private EntityManager empresarial;

    public RevogacaoPerfisTenantService(ContextoOrigemPersistencia origem, ContextoTenant tenant,
            ContextoOrganizacao organizacao, OrganizacaoRepository organizacoes, UsuarioPerfilRepository autoridades,
            PerfilService perfis, UsuarioPerfilService atribuicoes, PerfilPermissaoService permissoes,
            DiarioRevogacaoTenant diario, Assinador assinador, ObjectProvider<LeituraAutorizada> leitores,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager transacoes) {
        this.origem = origem;
        this.tenant = tenant;
        this.organizacao = organizacao;
        this.organizacoes = organizacoes;
        this.autoridades = autoridades;
        this.perfis = perfis;
        this.atribuicoes = atribuicoes;
        this.permissoes = permissoes;
        this.diario = diario;
        this.assinador = assinador;
        this.leitores = leitores;
        leitura = new TransactionTemplate(transacoes);
        leitura.setReadOnly(true);
        leitura.setTimeout(5);
        escrita = new TransactionTemplate(transacoes);
        escrita.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        escrita.setTimeout(5);
    }

    public void revogar(Tipo tipo, long id) {
        exigirForaDeTransacao();
        if (origem.getOrigem() != Origem.TENANT || id <= 0) {
            throw indisponivel();
        }
        long idTenant = tenant.getIdTenant();
        long idOrganizacao = organizacao.getIdOrganizacao();
        var alvo = leitura.execute(status -> consultar(tipo, idTenant, idOrganizacao, id, false));
        if (alvo == null) {
            throw indisponivel();
        }
        Evento evento = autorizar(alvo);
        if (diario.registrar(evento, assinador.intencao(evento)).isEmpty()) {
            throw new IllegalStateException("Intencao de revogacao nao confirmada.");
        }
        var recibo = java.util.Objects.requireNonNull(escrita.execute(status -> efetivar(alvo, evento)));
        if (!diario.confirmar(evento, recibo.digest(), recibo.revisaoPerfilResultante(), assinador.recibo(evento, recibo.digest()))) {
            throw new IllegalStateException("Revogacao aguarda conciliacao do comprovante.");
        }
    }

    private Comprovante efetivar(IntencaoRevogacaoPerfil alvo, Evento evento) {
        if (origem.getOrigem() != Origem.TENANT || tenant.getIdTenant() != alvo.tenant()
                || organizacao.getIdOrganizacao() != alvo.organizacao()
                || organizacoes.buscarPorIdEStatusParaAtualizacao(alvo.organizacao(), StatusEnum.ATIVO).isEmpty()) {
            throw indisponivel();
        }
        long idPerfil = alvo.perfilRelacionado() == null ? alvo.alvo() : alvo.perfilRelacionado();
        long revisaoPerfil = revisaoPerfil(idPerfil, alvo.organizacao(), true);
        var atual = consultar(alvo.tipo(), alvo.tenant(), alvo.organizacao(), alvo.alvo(), true);
        if (atual == null || !evento.equals(autorizar(atual))
                || !autoridades.buscarChavesPermissoesAtivasPorUsuarioEOrganizacao(evento.atorEmpresarial(),
                        alvo.organizacao(), EscopoPermissaoEnum.ORGANIZACAO, StatusEnum.ATIVO)
                        .contains(IntencaoRevogacaoPerfil.autoridade(evento.tipo()))) {
            throw indisponivel();
        }
        switch (alvo.tipo()) {
            case PERFIL -> perfis.excluirEmpresarial(alvo.alvo());
            case USUARIO_PERFIL -> atribuicoes.excluirEmpresarial(alvo.alvo());
            case PERFIL_PERMISSAO -> permissoes.excluirEmpresarial(alvo.alvo());
            default -> throw indisponivel();
        }
        empresarial.flush();
        var alterado = consultar(alvo.tipo(), alvo.tenant(), alvo.organizacao(), alvo.alvo(), false);
        long resultante = revisaoPerfil(idPerfil, alvo.organizacao(), false);
        if (alterado == null || alterado.estado() != StatusEnum.REMOVIDO
                || !java.util.Objects.equals(alvo.perfilRelacionado(), alterado.perfilRelacionado())
                || alterado.revisao() != Math.incrementExact(alvo.revisao())
                || resultante != Math.incrementExact(revisaoPerfil)) {
            throw indisponivel();
        }
        var recibo = alvo.perfilRelacionado() == null
                ? new Comprovante(IntencaoRevogacaoPerfil.reciboExecutado(evento), null)
                : new Comprovante(IntencaoRevogacaoPerfil.reciboExecutadoComPerfil(evento, resultante), resultante);
        gravarComprovante(evento, recibo);
        return recibo;
    }

    /** Recupera apenas o efeito histórico confirmado, sem despachar a revogação novamente. */
    public boolean recuperar(long idTenant, UUID id, Tipo tipo) {
        exigirForaDeTransacao();
        var evento = diario.consultarRevogacaoPerfil(idTenant, id, tipo);
        var leitor = leitores.getIfAvailable();
        if (evento.isEmpty() || leitor == null) {
            return false;
        }
        Evento original = evento.get();
        return leitor.ler(original)
                .filter(recibo -> IntencaoRevogacaoPerfil.comprovanteCorresponde(
                        original, recibo.digest(), recibo.revisaoPerfilResultante()))
                .filter(recibo -> diario.reconciliar(original, recibo.digest(), recibo.revisaoPerfilResultante(),
                        assinador.recibo(original, recibo.digest()))).isPresent();
    }

    private Evento autorizar(IntencaoRevogacaoPerfil alvo) {
        return alvo.autorizar(origem.getOrigem(), tenant.getIdTenant(), organizacao.getIdOrganizacao(),
                SecurityContextHolder.getContext().getAuthentication());
    }

    private long revisaoPerfil(long id, long idOrganizacao, boolean bloquear) {
        Number revisao = (Number) empresarial.createNativeQuery("""
                SELECT revisao_seguranca FROM perfil WHERE id = :id AND id_organizacao = :organizacao
                """ + (bloquear ? " AND status = 0 FOR UPDATE" : ""))
                .setParameter("id", id).setParameter("organizacao", idOrganizacao).getSingleResultOrNull();
        if (revisao == null || revisao.longValue() <= 0) {
            throw indisponivel();
        }
        return revisao.longValue();
    }

    private IntencaoRevogacaoPerfil consultar(Tipo tipo, long idTenant, long idOrganizacao, long alvo, boolean bloquear) {
        String sql = switch (tipo) {
            case PERFIL -> """
                    SELECT status, revisao_seguranca FROM perfil
                    WHERE id = :id AND id_organizacao = :organizacao
                    """;
            case USUARIO_PERFIL -> """
                    SELECT v.status, v.revisao_seguranca, v.id_perfil
                    FROM usuario_perfil v JOIN perfil p ON p.id = v.id_perfil
                    JOIN usuario_organizacao u ON u.id = v.id_usuario_organizacao
                    WHERE v.id = :id AND p.id_organizacao = :organizacao AND u.id_organizacao = :organizacao
                    """;
            case PERFIL_PERMISSAO -> """
                    SELECT v.status, v.revisao_seguranca, v.id_perfil
                    FROM perfil_permissao v JOIN perfil p ON p.id = v.id_perfil
                    WHERE v.id = :id AND p.id_organizacao = :organizacao
                    """;
            default -> throw indisponivel();
        };
        if (bloquear && tipo != Tipo.PERFIL) {
            sql += " FOR UPDATE OF v";
        }
        var linha = (Object[]) empresarial.createNativeQuery(sql).setParameter("id", alvo)
                .setParameter("organizacao", idOrganizacao).getSingleResultOrNull();
        if (linha == null) {
            return null;
        }
        int estado = ((Number) linha[0]).intValue();
        if (estado < 0 || estado >= StatusEnum.values().length) {
            throw indisponivel();
        }
        return new IntencaoRevogacaoPerfil(tipo, idTenant, idOrganizacao, alvo,
                tipo == Tipo.PERFIL ? null : ((Number) linha[2]).longValue(),
                ((Number) linha[1]).longValue(), StatusEnum.values()[estado]);
    }

    private void gravarComprovante(Evento evento, Comprovante recibo) {
        var id = evento.id();
        var hex = HexFormat.of();
        if (empresarial.createNativeQuery("""
                INSERT INTO tenant_recibo_alteracao_seguranca
                    (evento_id, tenant_id, tipo, alvo_id, relacionado_id, origem_evento,
                     autor_empresarial_id, revisao_produtor, digest_intencao, recibo_sha256, resultado, revisao_perfil_resultante)
                VALUES (:evento, :tenant, :tipo, :alvo, :relacionado, 'EMPRESARIAL',
                        :ator, :revisao, :intencao, :recibo, 'EXECUTADA', :revisaoPerfil)
                """).setParameter("evento", ByteBuffer.allocate(16).putLong(id.getMostSignificantBits())
                        .putLong(id.getLeastSignificantBits()).array())
                .setParameter("tenant", evento.tenant()).setParameter("tipo", evento.tipo().name())
                .setParameter("alvo", evento.alvo()).setParameter("relacionado", evento.relacionado())
                .setParameter("ator", evento.atorEmpresarial()).setParameter("revisao", evento.revisao())
                .setParameter("intencao", hex.parseHex(evento.digest()))
                .setParameter("recibo", hex.parseHex(recibo.digest()))
                .setParameter("revisaoPerfil", recibo.revisaoPerfilResultante()).executeUpdate() != 1) {
            throw new IllegalStateException("Comprovante de revogacao nao gravado.");
        }
    }

    private static void exigirForaDeTransacao() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Revogacao exige transacoes independentes.");
        }
    }

    private static ValidacaoException indisponivel() {
        return new ValidacaoException("Alvo de revogacao indisponivel ou alterado.");
    }

    public interface Assinador {
        byte[] intencao(Evento evento);
        byte[] recibo(Evento evento, String digest);
    }

    public record Comprovante(String digest, Long revisaoPerfilResultante) {}

    public interface LeituraAutorizada {
        Optional<Comprovante> ler(Evento evento);
    }
}
