package com.empresa.erp.domain.usuario.service;

import java.nio.ByteBuffer;
import java.util.HexFormat;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
@ConditionalOnExpression("${app.tenant.diario.troca-senha-habilitada:false} or ${app.tenant.diario.identidades-habilitadas:false} or ${app.tenant.diario.reset-senha-habilitada:false}")
public class DiarioSegurancaContaTenant {
    private final DiarioRevogacaoTenant diario;
    private final Assinador assinador;
    private final TransactionTemplate escrita;

    @PersistenceContext(unitName = "tenant")
    private EntityManager empresarial;

    public DiarioSegurancaContaTenant(DiarioRevogacaoTenant diario, Assinador assinador,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager transacoes) {
        this.diario = diario;
        this.assinador = assinador;
        escrita = new TransactionTemplate(transacoes);
        escrita.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        escrita.setTimeout(8);
    }

    /** O produtor deve revalidar identidade e revisão dentro da mutação. */
    public void executar(Evento evento, Supplier<String> mutacao) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Alteracao de seguranca exige transacoes independentes.");
        }
        if (diario.registrar(evento, assinador.intencao(evento)).isEmpty()) {
            throw new IllegalStateException("Intencao de seguranca nao confirmada.");
        }
        String digest = java.util.Objects.requireNonNull(escrita.execute(status -> {
            String recibo = mutacao.get();
            gravar(evento, recibo);
            return recibo;
        }));
        if (!diario.confirmar(evento, digest, assinador.recibo(evento, digest))) {
            throw new IllegalStateException("Alteracao de seguranca aguarda reconciliacao.");
        }
    }

    /** Reutilizado pelos dois comandos depois da verificação e do bloqueio do usuário. */
    String gravarSenhaERevogarSessoes(Evento evento, String verificador) {
        if (evento.tipo() != DiarioRevogacaoTenant.Tipo.CREDENCIAL_USUARIO
                || evento.origem() != DiarioRevogacaoTenant.Origem.EMPRESARIAL
                || !empresarial.isJoinedToTransaction()) {
            throw new IllegalStateException("Transacao da credencial indisponivel.");
        }
        if (empresarial.createNativeQuery("""
                UPDATE usuario SET senha = :verificador, atualizado_em = UTC_TIMESTAMP(6), atualizado_por = :ator
                WHERE id = :id AND status = 0 AND revisao_credencial = :revisao
                """).setParameter("verificador", verificador).setParameter("id", evento.alvo())
                .setParameter("ator", evento.atorEmpresarial()).setParameter("revisao", evento.revisao())
                .executeUpdate() != 1) {
            throw new IllegalStateException("Alteracao da credencial nao confirmada.");
        }
        empresarial.createNativeQuery("""
                UPDATE usuario_sessao SET status = 1, revogado_em = UTC_TIMESTAMP(6),
                    revogado_por = :ator, motivo_revogacao = 'ALTERACAO_SENHA'
                WHERE id_usuario = :id AND status = 0
                """).setParameter("ator", evento.atorEmpresarial()).setParameter("id", evento.alvo()).executeUpdate();
        Number resultante = (Number) empresarial.createNativeQuery("""
                SELECT revisao_credencial FROM usuario WHERE id = :id AND status = 0
                """).setParameter("id", evento.alvo()).getSingleResultOrNull();
        if (resultante == null) {
            throw new IllegalStateException("Revisao resultante indisponivel.");
        }
        return EvidenciaAlteracaoCredencial.comprovante(evento, resultante.longValue());
    }

    private void gravar(Evento evento, String recibo) {
        var id = evento.id();
        var hex = HexFormat.of();
        if (empresarial.createNativeQuery("""
                INSERT INTO tenant_recibo_alteracao_seguranca
                    (evento_id, tenant_id, tipo, alvo_id, origem_evento, autor_empresarial_id,
                     revisao_produtor, digest_intencao, recibo_sha256, resultado)
                VALUES (:evento, :tenant, :tipo, :alvo, 'EMPRESARIAL', :ator,
                        :revisao, :intencao, :recibo, 'EXECUTADA')
                """).setParameter("evento", ByteBuffer.allocate(16).putLong(id.getMostSignificantBits())
                        .putLong(id.getLeastSignificantBits()).array())
                .setParameter("tenant", evento.tenant()).setParameter("tipo", evento.tipo().name())
                .setParameter("alvo", evento.alvo()).setParameter("ator", evento.atorEmpresarial())
                .setParameter("revisao", evento.revisao()).setParameter("intencao", hex.parseHex(evento.digest()))
                .setParameter("recibo", hex.parseHex(recibo)).executeUpdate() != 1) {
            throw new IllegalStateException("Comprovante de seguranca nao gravado.");
        }
    }

    public interface Assinador extends RecuperacaoAlteracaoCredencialTenant.Assinador {
        byte[] intencao(Evento evento);
    }
}
