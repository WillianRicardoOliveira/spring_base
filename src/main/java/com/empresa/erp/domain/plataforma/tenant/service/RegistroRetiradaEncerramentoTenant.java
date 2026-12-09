package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.FonteInventario;
import com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant.Efeito;
import com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant.Intencao;
import com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant.Recurso;
import com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant.Resultado;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Repository
public class RegistroRetiradaEncerramentoTenant implements ExecutorRetiradaEncerramentoTenant.RegistroIntencoes {

    private final ContextoOrigemPersistencia origem;
    private final EncerramentoTenantService encerramento;
    private final ObjectProvider<FonteInventario> inventarios;
    private final TransactionTemplate transacao;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public RegistroRetiradaEncerramentoTenant(ContextoOrigemPersistencia origem, EncerramentoTenantService encerramento,
            ObjectProvider<FonteInventario> inventarios,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager gerenciador) {
        this.origem = origem;
        this.encerramento = encerramento;
        this.inventarios = inventarios;
        this.transacao = new TransactionTemplate(gerenciador);
        this.transacao.setTimeout(5);
    }

    @Override
    public Intencao reservar(Recurso recurso) {
        exigirForaDeTransacao();
        if (!Boolean.TRUE.equals(transacao.execute(status -> {
            autorizar();
            return alvoValido(recurso, recurso.alvo().revisaoOperacao());
        }))) {
            return null;
        }
        var fonte = inventarios.getIfAvailable();
        var inventario = fonte == null ? null : fonte.observarInventario(recurso.alvo());
        if (inventario == null || !recurso.alvo().equals(inventario.alvo()) || !inventario.completo()
                || inventario.recursos().size() > 256) {
            return null;
        }
        var candidatos = inventario.recursos().stream()
                .filter(p -> p.recurso().tipo() == recurso.tipo() && p.recurso().referencia().equals(recurso.referencia()))
                .toList();
        if (candidatos.size() != 1 || candidatos.get(0).preservar()
                || candidatos.get(0).tenant() != recurso.alvo().tenant()
                || candidatos.get(0).localizacao() != recurso.alvo().localizacao()
                || candidatos.get(0).recurso().situacao() == EvidenciaEncerramentoTenantPort.Situacao.PRESERVADO) {
            return null;
        }
        return transacao.execute(status -> reservarComAuditoria(recurso, candidatos.get(0).recurso().situacao()));
    }

    private Intencao reservarComAuditoria(Recurso recurso, EvidenciaEncerramentoTenantPort.Situacao observada) {
        long ator = autorizar();
        long anterior = recurso.alvo().revisaoOperacao();
        if (!alvoValido(recurso, anterior)) {
            return null;
        }
        Object[] linha = buscar(recurso);
        if (linha == null) {
            return null;
        }
        if (linha[0] != null) {
            return new Intencao(recurso, uuid((byte[]) linha[0]), false);
        }
        if (observada != EvidenciaEncerramentoTenantPort.Situacao.PENDENTE || !"PENDENTE".equals(linha[1])) {
            return null;
        }
        if (central.createNativeQuery("""
                SELECT id FROM tenant_encerramento_recurso
                WHERE operacao_id = :operacao AND estado_despacho = 'RESERVADO'
                  AND despacho_expira_em > UTC_TIMESTAMP(6) LIMIT 1 FOR UPDATE
                """).setParameter("operacao", recurso.alvo().operacao()).getSingleResultOrNull() != null) {
            return null;
        }
        UUID chave = UUID.randomUUID();
        long nova = Math.incrementExact(anterior);
        exigirUma(central.createNativeQuery("""
                UPDATE tenant_encerramento_recurso
                SET chave_despacho = :chave, revisao_despacho = :nova, revisao_operacao = :nova, solicitado_por = :ator,
                    estado_despacho = 'RESERVADO', intencao_em = UTC_TIMESTAMP(6),
                    despacho_expira_em = UTC_TIMESTAMP(6) + INTERVAL 30 SECOND
                WHERE operacao_id = :operacao AND tipo = :tipo AND referencia = :referencia
                  AND estado = 'PENDENTE' AND chave_despacho IS NULL
                """).setParameter("chave", bytes(chave)).setParameter("nova", nova).setParameter("ator", ator)
                .setParameter("operacao", recurso.alvo().operacao()).setParameter("tipo", recurso.tipo().name())
                .setParameter("referencia", referencia(recurso)).executeUpdate());
        avancar(recurso, anterior, nova, "EM_ANDAMENTO");
        auditar(recurso, nova, ator, "RETIRADA_RESERVADA", "EM_ANDAMENTO", "CONFIRMADO", null);
        return new Intencao(recurso, chave, true);
    }

    @Override
    public boolean vigente(Intencao intencao) {
        exigirForaDeTransacao();
        return Boolean.TRUE.equals(transacao.execute(status -> {
            autorizar();
            Recurso recurso = intencao.recurso();
            if (!alvoValido(recurso, revisaoVigente(intencao))) {
                return false;
            }
            Object[] linha = buscar(recurso);
            return corresponde(intencao, linha)
                    && (!intencao.autorizaDespacho() || ("RESERVADO".equals(linha[2]) && habilitado(linha[3])));
        }));
    }

    @Override
    public boolean confirmar(Intencao intencao, Efeito efeito) {
        exigirForaDeTransacao();
        return Boolean.TRUE.equals(transacao.execute(status -> {
            long ator = autorizar();
            Recurso recurso = intencao.recurso();
            long anterior = revisaoVigente(intencao);
            if (!alvoValido(recurso, anterior)) {
                return false;
            }
            Object[] linha = buscar(recurso);
            if (!corresponde(intencao, linha) || (intencao.autorizaDespacho() && !habilitado(linha[3]))) {
                return false;
            }
            boolean confirmado = efeito.resultado() == Resultado.CONFIRMADO;
            byte[] recibo = confirmado ? HexFormat.of().parseHex(efeito.recibo()) : null;
            if ("CONFIRMADO".equals(linha[2])) {
                return confirmado && java.util.Arrays.equals(recibo, (byte[]) linha[4]);
            }
            if (!confirmado && !intencao.autorizaDespacho()
                    && "RESERVADO".equals(linha[2]) && habilitado(linha[3])) {
                return false;
            }
            if (!confirmado && "RECONCILIACAO".equals(linha[2])) {
                return true;
            }
            long nova = Math.incrementExact(anterior);
            exigirUma(central.createNativeQuery("""
                    UPDATE tenant_encerramento_recurso
                    SET estado = :estado, estado_despacho = :despacho, revisao_operacao = :nova, recibo = :recibo,
                        resolvido_em = IF(:confirmado, UTC_TIMESTAMP(6), NULL), verificado_em = UTC_TIMESTAMP(6)
                    WHERE operacao_id = :operacao AND tipo = :tipo AND referencia = :referencia
                      AND chave_despacho = :chave AND estado_despacho IN ('RESERVADO', 'RECONCILIACAO')
                    """).setParameter("estado", confirmado ? "RETIRADO" : "INDETERMINADO")
                    .setParameter("despacho", confirmado ? "CONFIRMADO" : "RECONCILIACAO")
                    .setParameter("nova", nova).setParameter("recibo", recibo).setParameter("confirmado", confirmado)
                    .setParameter("operacao", recurso.alvo().operacao()).setParameter("tipo", recurso.tipo().name())
                    .setParameter("referencia", referencia(recurso)).setParameter("chave", bytes(intencao.chave()))
                    .executeUpdate());
            String estado = confirmado ? "EM_ANDAMENTO" : "RECONCILIACAO";
            avancar(recurso, anterior, nova, estado);
            auditar(recurso, nova, ator, "RECURSO_OBSERVADO", estado, confirmado ? "CONFIRMADO" : "INDETERMINADO",
                    confirmado ? null : "EFEITO_INDETERMINADO");
            return true;
        }));
    }

    private Object[] buscar(Recurso recurso) {
        return (Object[]) central.createNativeQuery("""
                SELECT chave_despacho, estado, estado_despacho, despacho_expira_em > UTC_TIMESTAMP(6), recibo
                FROM tenant_encerramento_recurso
                WHERE operacao_id = :operacao AND tipo = :tipo AND referencia = :referencia FOR UPDATE
                """).setParameter("operacao", recurso.alvo().operacao()).setParameter("tipo", recurso.tipo().name())
                .setParameter("referencia", referencia(recurso)).getSingleResultOrNull();
    }

    private void avancar(Recurso recurso, long anterior, long nova, String estado) {
        exigirUma(central.createNativeQuery("""
                UPDATE tenant_encerramento SET revisao_operacao = :nova, estado = :estado, atualizado_em = UTC_TIMESTAMP(6)
                WHERE id = :operacao AND revisao_operacao = :anterior AND etapa = 'RETIRAR_RECURSOS'
                """).setParameter("operacao", recurso.alvo().operacao()).setParameter("nova", nova)
                .setParameter("estado", estado).setParameter("anterior", anterior).executeUpdate());
    }

    private void auditar(Recurso recurso, long revisao, long ator, String tipo, String estado, String resultado,
            String falha) {
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_encerramento_evento
                    (operacao_id, revisao_operacao, ator_id, tipo, estado, etapa, resultado, codigo_falha)
                VALUES (:operacao, :revisao, :ator, :tipo, :estado, 'RETIRAR_RECURSOS', :resultado, :falha)
                """).setParameter("operacao", recurso.alvo().operacao()).setParameter("revisao", revisao)
                .setParameter("ator", ator).setParameter("tipo", tipo).setParameter("estado", estado)
                .setParameter("resultado", resultado).setParameter("falha", falha).executeUpdate());
    }

    private boolean alvoValido(Recurso recurso, long revisao) {
        var esperado = recurso.alvo();
        var atual = encerramento.alvoAtual(esperado.tenant(), revisao);
        return atual != null && atual.operacao() == esperado.operacao() && atual.localizacao() == esperado.localizacao()
                && atual.revisaoCatalogo() == esperado.revisaoCatalogo() && atual.geracao() == esperado.geracao()
                && atual.revisaoLocalizacao() == esperado.revisaoLocalizacao()
                && atual.revisaoServidor() == esperado.revisaoServidor();
    }

    private long autorizar() {
        return OperadorCatalogoTenant.exigir(origem, central, EncerramentoTenantService.AUTORIDADE);
    }

    private static long revisaoVigente(Intencao intencao) {
        long revisao = intencao.recurso().alvo().revisaoOperacao();
        return intencao.autorizaDespacho() ? Math.incrementExact(revisao) : revisao;
    }

    private static boolean corresponde(Intencao intencao, Object[] linha) {
        return linha != null && linha[0] instanceof byte[] chave && intencao.chave().equals(uuid(chave));
    }

    private static boolean habilitado(Object valor) {
        return Boolean.TRUE.equals(valor) || valor instanceof Number numero && numero.intValue() == 1;
    }

    private static byte[] referencia(Recurso recurso) {
        return recurso.referencia().getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] bytes(UUID chave) {
        return ByteBuffer.allocate(16).putLong(chave.getMostSignificantBits()).putLong(chave.getLeastSignificantBits()).array();
    }

    private static UUID uuid(byte[] chave) {
        var buffer = ByteBuffer.wrap(chave);
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    private static void exigirForaDeTransacao() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("A retirada exige transacoes centrais independentes.");
        }
    }

    private static void exigirUma(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Checkpoint de retirada nao confirmado.");
        }
    }
}
