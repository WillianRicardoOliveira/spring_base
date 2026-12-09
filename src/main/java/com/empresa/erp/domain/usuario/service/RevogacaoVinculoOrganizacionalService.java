package com.empresa.erp.domain.usuario.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
@ConditionalOnProperty(prefix = "app.tenant.diario", name = "vinculos-habilitados", havingValue = "true")
public class RevogacaoVinculoOrganizacionalService {
    private final UsuarioService usuarios;
    private final OrganizacaoRepository organizacoes;
    private final ContextoOrganizacao organizacao;
    private final ContextoOrigemPersistencia origem;
    private final ContextoTenant tenant;
    private final DiarioRevogacaoTenant diario;
    private final Assinador assinador;
    private final org.springframework.beans.factory.ObjectProvider<LeituraAutorizada> leitores;
    private final TransactionTemplate leitura;
    private final TransactionTemplate escrita;

    @PersistenceContext(unitName = "tenant")
    private EntityManager empresarial;

    public RevogacaoVinculoOrganizacionalService(UsuarioService usuarios, OrganizacaoRepository organizacoes,
            ContextoOrganizacao organizacao, ContextoOrigemPersistencia origem, ContextoTenant tenant,
            DiarioRevogacaoTenant diario, Assinador assinador,
            org.springframework.beans.factory.ObjectProvider<LeituraAutorizada> leitores,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager transacoes) {
        this.usuarios = usuarios;
        this.organizacoes = organizacoes;
        this.organizacao = organizacao;
        this.origem = origem;
        this.tenant = tenant;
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

    public void revogar(long usuario) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Revogacao exige transacoes independentes.");
        }
        long ator = autorizar();
        if (usuario <= 0 || usuario == ator) {
            throw new ValidacaoException("O usuario nao pode remover o proprio acesso a organizacao.");
        }
        long idTenant = tenant.getIdTenant();
        long idOrganizacao = organizacao.getIdOrganizacao();
        var observado = leitura.execute(status -> consultar(usuario, idOrganizacao, false));
        if (observado == null) {
            throw vinculoInvalido();
        }
        if (!observado.ativo()) {
            if (observado.revisao() <= 1) {
                throw vinculoInvalido();
            }
            var anterior = evento(idTenant, usuario, idOrganizacao, ator, observado.id(), observado.revisao() - 1);
            String comprovante = recibo(anterior);
            if (!Boolean.TRUE.equals(leitura.execute(status -> comprovanteGravado(anterior, comprovante)))) {
                throw vinculoInvalido();
            }
            confirmar(anterior, comprovante);
            return;
        }
        var evento = evento(idTenant, usuario, idOrganizacao, ator, observado.id(), observado.revisao());
        if (diario.registrar(evento, assinador.intencao(evento)).isEmpty()) {
            throw new IllegalStateException("Intencao de revogacao do vinculo nao confirmada.");
        }
        String comprovante = recibo(evento);
        escrita.executeWithoutResult(status -> {
            if (ator != autorizar() || tenant.getIdTenant() != idTenant || organizacao.getIdOrganizacao() != idOrganizacao
                    || organizacoes.buscarPorIdEStatusParaAtualizacao(idOrganizacao, StatusEnum.ATIVO).isEmpty()) {
                throw vinculoInvalido();
            }
            var atual = consultar(usuario, idOrganizacao, true);
            if (marcadorNaoExecutadaGravado(evento, marcador(evento))) {
                throw vinculoInvalido();
            }
            if (atual != null && atual.id() == observado.id() && !atual.ativo()
                    && atual.revisao() == Math.incrementExact(observado.revisao())
                    && comprovanteGravado(evento, comprovante)) {
                return;
            }
            if (!observado.equals(atual)) {
                throw vinculoInvalido();
            }
            usuarios.excluir(usuario);
            empresarial.flush();
            var atualizado = consultar(usuario, idOrganizacao, false);
            if (atualizado == null || atualizado.id() != observado.id() || atualizado.ativo()
                    || atualizado.revisao() != Math.incrementExact(observado.revisao())) {
                throw new IllegalStateException("Revisao da revogacao nao confirmada.");
            }
            gravarComprovante(evento, comprovante, "EXECUTADA");
        });
        confirmar(evento, comprovante);
    }

    /** Bloqueia a execução futura de uma intenção original, sem modificar o vínculo. */
    public String marcarNaoExecutada(Evento evento) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Marcacao exige transacoes independentes.");
        }
        long ator = autorizar();
        if (evento == null || evento.tipo() != DiarioRevogacaoTenant.Tipo.VINCULO_ORGANIZACIONAL
                || evento.origem() != DiarioRevogacaoTenant.Origem.EMPRESARIAL
                || !Long.valueOf(ator).equals(evento.atorEmpresarial())
                || tenant.getIdTenant() != evento.tenant()
                || !organizacao.getIdOrganizacao().equals(evento.organizacao())
                || !diario.permiteMarcarNaoExecutada(evento)) {
            throw vinculoInvalido();
        }
        String digest = marcador(evento);
        escrita.executeWithoutResult(status -> {
            if (autorizar() != ator || tenant.getIdTenant() != evento.tenant()
                    || !organizacao.getIdOrganizacao().equals(evento.organizacao())
                    || organizacoes.buscarPorIdEStatusParaAtualizacao(evento.organizacao(), StatusEnum.ATIVO).isEmpty()) {
                throw vinculoInvalido();
            }
            var atual = consultar(evento.alvo(), evento.organizacao(), true);
            if (atual == null || atual.id() != evento.relacionado() || !atual.ativo()
                    || atual.revisao() != evento.revisao()) {
                throw vinculoInvalido();
            }
            if (!marcadorNaoExecutadaGravado(evento, digest)) {
                gravarComprovante(evento, digest, "NAO_EXECUTADA");
            }
        });
        return digest;
    }

    private static String marcador(Evento evento) {
        return hash("dpt-vinculo-nao-executado-v1:" + evento.id() + ":" + evento.digest() + ":" + evento.revisao());
    }

    /** Confirma somente o comprovante do efeito histórico; não altera o vínculo atual. */
    public boolean recuperar(long idTenant, UUID id) {
        var pendencia = diario.consultarRevogacaoVinculo(idTenant, id);
        if (pendencia.isEmpty()) {
            return false;
        }
        Evento evento = pendencia.get();
        String esperado = recibo(evento);
        var leitor = leitores.getIfAvailable();
        if (leitor == null) {
            return false;
        }
        var observado = leitor.ler(evento).filter(esperado::equals);
        if (observado.isEmpty()) {
            diario.marcarRevogacaoIndeterminada(evento);
            return false;
        }
        return diario.reconciliar(evento, esperado, assinador.recibo(evento, esperado));
    }

    public boolean encerrarSemEfeito(long idTenant, UUID id,
            com.empresa.erp.domain.plataforma.tenant.service.EncerramentoSemEfeitoVinculo.Observacao observacao,
            com.empresa.erp.domain.plataforma.tenant.service.EncerramentoSemEfeitoVinculo.Destino destino,
            byte[] prova) {
        var evento = diario.consultarRevogacaoVinculo(idTenant, id);
        var leitor = leitores.getIfAvailable();
        if (evento.isEmpty() || leitor == null
                || !com.empresa.erp.domain.plataforma.tenant.service.EncerramentoSemEfeitoVinculo.corresponde(
                        evento.get(), observacao, destino)
                || leitor.lerMarcador(evento.get(), destino).filter(observacao.bloqueioSha256()::equals).isEmpty()) {
            return false;
        }
        return diario.concluirNaoExecutada(evento.get(), observacao, destino, prova);
    }

    private long autorizar() {
        var autenticacao = SecurityContextHolder.getContext().getAuthentication();
        if (origem.getOrigem() != ContextoOrigemPersistencia.Origem.TENANT || autenticacao == null
                || !autenticacao.isAuthenticated()
                || !(autenticacao.getPrincipal() instanceof com.empresa.erp.core.security.model.UsuarioAutenticado ator)
                || !ator.isEnabled() || ator.getId() == null || ator.getId() <= 0
                || autenticacao.getAuthorities().stream().noneMatch(a -> "ACESSO_USUARIO_EXCLUIR".equals(a.getAuthority()))) {
            throw new AccessDeniedException("Operador nao autorizado para revogar acesso organizacional.");
        }
        return ator.getId();
    }

    private Vinculo consultar(long usuario, long organizacaoId, boolean bloquear) {
        var linha = (Object[]) empresarial.createNativeQuery("""
                SELECT v.id, v.revisao_seguranca, v.status
                FROM usuario_organizacao v JOIN usuario u ON u.id = v.id_usuario
                WHERE v.id_usuario = :usuario AND v.id_organizacao = :organizacao AND u.status = :ativo
                """ + (bloquear ? " FOR UPDATE" : ""))
                .setParameter("usuario", usuario).setParameter("organizacao", organizacaoId)
                .setParameter("ativo", StatusEnum.ATIVO.ordinal()).getSingleResultOrNull();
        return linha == null ? null : new Vinculo(((Number) linha[0]).longValue(), ((Number) linha[1]).longValue(),
                ((Number) linha[2]).intValue() == StatusEnum.ATIVO.ordinal());
    }

    private void gravarComprovante(Evento evento, String comprovante, String resultado) {
        if (empresarial.createNativeQuery("""
                INSERT INTO tenant_recibo_alteracao_seguranca
                    (evento_id, tenant_id, tipo, alvo_id, relacionado_id, organizacao_id, origem_evento,
                     autor_empresarial_id, revisao_produtor, digest_intencao, recibo_sha256, resultado)
                VALUES (:evento, :tenant, 'VINCULO_ORGANIZACIONAL', :usuario, :vinculo, :organizacao,
                        'EMPRESARIAL', :ator, :revisao, :intencao, :recibo, :resultado)
                """).setParameter("evento", bytes(evento.id())).setParameter("tenant", evento.tenant())
                .setParameter("usuario", evento.alvo()).setParameter("vinculo", evento.relacionado())
                .setParameter("organizacao", evento.organizacao()).setParameter("ator", evento.atorEmpresarial())
                .setParameter("revisao", evento.revisao()).setParameter("intencao", HexFormat.of().parseHex(evento.digest()))
                .setParameter("recibo", HexFormat.of().parseHex(comprovante)).setParameter("resultado", resultado).executeUpdate() != 1) {
            throw new IllegalStateException("Comprovante do vinculo nao gravado.");
        }
    }

    private boolean comprovanteGravado(Evento evento, String comprovante) {
        return comprovanteGravado(evento, comprovante, "EXECUTADA");
    }

    private boolean marcadorNaoExecutadaGravado(Evento evento, String comprovante) {
        return comprovanteGravado(evento, comprovante, "NAO_EXECUTADA");
    }

    private boolean comprovanteGravado(Evento evento, String comprovante, String resultado) {
        return empresarial.createNativeQuery("""
                SELECT evento_id FROM tenant_recibo_alteracao_seguranca
                WHERE evento_id = :evento AND tenant_id = :tenant
                  AND digest_intencao = :intencao AND recibo_sha256 = :recibo AND resultado = :resultado
                """).setParameter("evento", bytes(evento.id())).setParameter("tenant", evento.tenant())
                .setParameter("intencao", HexFormat.of().parseHex(evento.digest()))
                .setParameter("recibo", HexFormat.of().parseHex(comprovante)).setParameter("resultado", resultado).getSingleResultOrNull() != null;
    }

    private void confirmar(Evento evento, String comprovante) {
        if (!diario.confirmar(evento, comprovante, assinador.recibo(evento, comprovante))) {
            throw new IllegalStateException("Revogacao do vinculo aguarda conciliacao.");
        }
    }

    private static Evento evento(long tenant, long usuario, long organizacao, long ator, long vinculo, long revisao) {
        String dados = "dpt-vinculo-revogado-v1:" + tenant + ":" + vinculo + ":" + usuario + ":" + organizacao
                + ":" + ator + ":" + revisao;
        return new Evento(tenant, UUID.nameUUIDFromBytes(dados.getBytes(StandardCharsets.US_ASCII)),
                DiarioRevogacaoTenant.Tipo.VINCULO_ORGANIZACIONAL, usuario, vinculo, organizacao,
                DiarioRevogacaoTenant.Origem.EMPRESARIAL, null, ator, null, revisao, hash(dados));
    }

    private static String recibo(Evento evento) {
        return hash("dpt-vinculo-recibo-v1:" + evento.id() + ":" + evento.digest() + ":"
                + Math.incrementExact(evento.revisao()));
    }

    private static byte[] bytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    private static String hash(String dados) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(dados.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Digest de vinculo indisponivel.");
        }
    }

    private static ValidacaoException vinculoInvalido() {
        return new ValidacaoException("Vinculo organizacional indisponivel ou alterado.");
    }

    private record Vinculo(long id, long revisao, boolean ativo) {
    }

    public interface LeituraAutorizada {
        java.util.Optional<String> ler(Evento evento);

        default java.util.Optional<String> lerMarcador(Evento evento,
                com.empresa.erp.domain.plataforma.tenant.service.EncerramentoSemEfeitoVinculo.Destino destino) {
            return java.util.Optional.empty();
        }
    }

    public interface Assinador {
        byte[] intencao(Evento evento);
        byte[] recibo(Evento evento, String digest);
    }
}
