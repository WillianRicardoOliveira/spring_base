package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;



import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.conexao.PreparacaoRecuperacaoTenant.Preparado;
import com.empresa.erp.core.tenant.conexao.ReciboRestauracaoAssinado;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Chave;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Posse;

/** Acionador para composição explícita com adaptadores autorizados. Sem scheduler ou entrada HTTP. */
public final class AcionadorManutencaoTenant {

    private final PosseManutencaoTenantRepository catalogo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empresa.erp.core.tenant.conexao.PreparacaoRecuperacaoTenant.FontesPosRestauracao fontesPosRestauracao;


    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private Restauracao restauracaoAutorizada;

    public Resultado recuperar(Posse posse, PlanoRecuperacao plano) {
        return recuperar(posse, plano, restauracaoAutorizada);
    }

    public AcionadorManutencaoTenant(PosseManutencaoTenantRepository catalogo) {
        this.catalogo = Objects.requireNonNull(catalogo);

    }

    public boolean autorizarObservacao() {
        return foraDaTransacao() && catalogo.verificadorDisponivel();
    }

    public Posse avancarPreparacaoEvolucao(Posse posse, String evidencia) {
        if (posse == null || !autorizarObservacao() || !catalogo.avancarPreparacaoEvolucao(posse, evidencia)) {
            return null;
        }
        var chave = posse.chave();
        return new Posse(new Chave(chave.tenant(), chave.operacao(), Math.incrementExact(chave.revisao())),
                posse.executor(), posse.geracao(), "PREFLIGHT".equals(posse.etapa()) ? "DRENAGEM" : "APLICACAO");
    }

    public Posse adquirirEvolucao(Chave chave, int segundos) {
        return chave != null && autorizarObservacao()
                ? catalogo.adquirirEvolucao(chave, UUID.randomUUID(), segundos) : null;
    }

    public String observarEvolucao(PlanoEvolucao plano, UUID despacho) {
        var posse = plano.posse();
        var chave = posse.chave();
        long revisao = Math.incrementExact(chave.revisao());
        var registrada = new Chave(chave.tenant(), chave.operacao(), revisao);
        return catalogo.observarRecibo(new PosseManutencaoTenantRepository.IntencaoObservada(registrada,
                despacho, posse.geracao(), revisao, posse.etapa(), plano.digest(), plano.atestado()));
    }

    public Posse autorizarNovaValidacao(Chave chave, UUID despacho, int segundos) {
        return chave != null && despacho != null && autorizarObservacao()
                ? catalogo.autorizarNovaValidacao(chave, despacho, UUID.randomUUID(), segundos) : null;
    }

    public Resultado retomarConclusaoEvolucao(Chave chave, UUID despacho) {
        if (chave == null || despacho == null || !foraDaTransacao()) {
            return Resultado.INELEGIVEL;
        }
        if (catalogo.conclusaoEvolucaoConfirmada(chave, despacho)) {
            return Resultado.CONCLUIDA;
        }
        if (catalogo.retomarConclusaoEvolucao(chave, despacho)) {
            return Resultado.CONCLUIDA;
        }
        catalogo.encaminharConclusaoExpirada(chave, despacho);
        return catalogo.conclusaoEvolucaoConfirmada(chave, despacho) ? Resultado.CONCLUIDA : Resultado.RECONCILIACAO;
    }

    /** Retoma somente a intenção original; não chama o executor de migrations. */
    public Resultado retomarEvolucao(Chave chave, UUID despacho) {
        if (chave == null || despacho == null || !autorizarObservacao()) {
            return Resultado.INELEGIVEL;
        }
        if (catalogo.reconciliar(chave, despacho)) {
            return Resultado.CHECKPOINT;
        }
        if (!catalogo.expirarEvolucao(chave, despacho)) {
            return Resultado.RECONCILIACAO;
        }
        var revisada = new Chave(chave.tenant(), chave.operacao(), Math.incrementExact(chave.revisao()));
        return catalogo.reconciliar(revisada, despacho) ? Resultado.CHECKPOINT : Resultado.RECONCILIACAO;
    }

    public Resultado evoluir(Posse posse, PlanoEvolucao plano, Evolucao adaptador) {
        if (plano == null || adaptador == null || posse == null || !"APLICACAO".equals(posse.etapa())
                || !posse.equals(plano.posse()) || !foraDaTransacao()) {
            return Resultado.INELEGIVEL;
        }
        if (!catalogo.observadorEvolucaoDisponivel()) {
            return Resultado.INELEGIVEL;
        }

        return despachar(posse, plano.digest(), plano.atestado(),
                (chave, vigente) -> adaptador.aplicar(plano, chave, vigente));
    }

    public Resultado recuperar(Posse posse, PlanoRecuperacao plano, Restauracao adaptador) {
        if (plano == null || adaptador == null || posse == null || !"RESTAURACAO".equals(posse.etapa())
                || !posse.equals(plano.posse()) || !foraDaTransacao()
                || posse.chave().tenant() != plano.preparado().alvo().tenant()
                || posse.chave().operacao() != plano.preparado().alvo().operacao()
                || posse.chave().revisao() != plano.preparado().alvo().revisaoOperacao()) {
            return Resultado.INELEGIVEL;
        }
        String digest;
        try {
            digest = ReciboRestauracaoAssinado.sha256(
                    ReciboRestauracaoAssinado.requisicao(plano.preparado().artefato()));
        } catch (IllegalArgumentException falha) {
            return Resultado.INELEGIVEL;
        }
        return despachar(posse, digest, plano.atestado(),
                (chave, vigente) -> adaptador.restaurar(plano, chave, vigente));
    }

    public Resultado retomarRestauracao(Chave chave, UUID despacho) {
        if (chave == null || despacho == null || !foraDaTransacao() || !catalogo.verificadorRestauracaoDisponivel()) {
            return Resultado.INELEGIVEL;
        }
        if (catalogo.reconciliarRestauracao(chave, despacho)) {
            return Resultado.CHECKPOINT;
        }
        if (!catalogo.expirarRestauracao(chave, despacho)) {
            return Resultado.RECONCILIACAO;
        }
        var revisada = new Chave(chave.tenant(), chave.operacao(), Math.incrementExact(chave.revisao()));
        return catalogo.reconciliarRestauracao(revisada, despacho) ? Resultado.CHECKPOINT : Resultado.RECONCILIACAO;
    }

    /** Nova posse para observar uma intenção existente, sem autorização para reaplicar a geração. */
    public Posse retomarSegurancaAposExpiracao(Chave chave, int segundos) {
        return chave != null && foraDaTransacao() && fontesPosRestauracao != null
                ? catalogo.retomarPosseSeguranca(chave, UUID.randomUUID(), segundos) : null;
    }

    public boolean validarAposRestauracao(Preparado preparado, Posse posse) {
        if (preparado == null || posse == null || !foraDaTransacao() || fontesPosRestauracao == null
                || posse.chave().tenant() != preparado.alvo().tenant()
                || posse.chave().operacao() != preparado.alvo().operacao()) {
            return false;
        }
        var destino = preparado.artefato().plano().destino();
        if (!catalogo.validacaoRecuperacaoVigente(posse, preparado.alvo().localizacao(),
                destino.localizacao(), destino.banco())) {
            return false;
        }
        var contexto = fontesPosRestauracao.resolver(preparado, posse).orElse(null);
        if (contexto == null) {
            return false;
        }
        String digest = contexto.digestGeracao(preparado);
        if (digest == null) {
            return false;
        }
        long origem = preparado.alvo().localizacao();
        var seguranca = "VALIDACAO".equals(posse.etapa())
                ? catalogo.avancarSegurancaRecuperacao(posse, origem, destino.localizacao(), destino.banco()) : posse;
        if (seguranca == null || !catalogo.validacaoRecuperacaoVigente(seguranca, origem, destino.localizacao(), destino.banco())) {
            return false;
        }
        var intencao = catalogo.intencaoSeguranca(seguranca, digest);
        if (intencao == null) {
            var fonte = fontesPosRestauracao.resolverEscritaGeracao(preparado, seguranca).orElse(null);
            if (!contexto.autorizaEscritaInicial(preparado, fonte, seguranca)) {
                return false;
            }
            var inicial = catalogo.reservarGeracaoRecuperacao(seguranca, UUID.randomUUID(), digest,
                    origem, destino.localizacao(), destino.banco());
            if (inicial == null || !contexto.aplicarGeracaoInicial(preparado, fonte, inicial.posse(),
                    () -> catalogo.despachoVigente(inicial.posse(), inicial.despacho())
                            && catalogo.validacaoRecuperacaoVigente(inicial.posse(), origem, destino.localizacao(), destino.banco()))) {
                return false;
            }
            intencao = inicial;
        }
        var comprovacao = fontesPosRestauracao.resolverComprovacaoGeracao(preparado, intencao.posse()).orElse(null);
        return comprovacao != null && contexto.expira() - System.nanoTime() > 0
                && digest.equals(comprovacao.digestGeracao(preparado))
                && comprovacao.reconciliar(preparado, intencao.posse(), catalogo)
                && contexto.expira() - System.nanoTime() > 0
                && catalogo.confirmarCheckpointSeguranca(intencao, origem, destino.localizacao(), destino.banco());
    }

    private Resultado despachar(Posse posse, String digest, String atestado, Efeito efeito) {
        boolean verificadorDisponivel = "RESTAURACAO".equals(posse.etapa())
                ? catalogo.verificadorRestauracaoDisponivel() : catalogo.verificadorDisponivel();
        if (!verificadorDisponivel) {
            return Resultado.INELEGIVEL;
        }
        UUID despacho = UUID.randomUUID();
        if (!catalogo.registrarIntencao(posse, despacho, digest, atestado)) {
            return Resultado.INELEGIVEL;
        }
        var chave = posse.chave();
        var registrada = new Posse(new Chave(chave.tenant(), chave.operacao(), Math.incrementExact(chave.revisao())),
                posse.executor(), posse.geracao(), posse.etapa());
        BooleanSupplier vigente = () -> catalogo.despachoVigente(registrada, despacho);
        if (!vigente.getAsBoolean()) {
            return Resultado.RECONCILIACAO;
        }
        final String recibo;
        try {
            recibo = efeito.executar(despacho, vigente);
            var intencao = new PosseManutencaoTenantRepository.IntencaoObservada(registrada.chave(), despacho,
                    registrada.geracao(), registrada.chave().revisao(), registrada.etapa(), digest, atestado);
            if (recibo == null || !vigente.getAsBoolean() || !catalogo.autenticarRecibo(intencao, recibo)) {
                return Resultado.RECONCILIACAO;
            }
        } catch (RuntimeException falhaExterna) {
            return Resultado.RECONCILIACAO;
        }
        if (!catalogo.confirmarEfeito(registrada, despacho, recibo)) {
            return Resultado.RECONCILIACAO;
        }
        if ("APLICACAO".equals(registrada.etapa())) {
            var revisaoValidacao = new Chave(chave.tenant(), chave.operacao(),
                    Math.incrementExact(registrada.chave().revisao()));
            if (catalogo.retomarConclusaoEvolucao(revisaoValidacao, despacho)) {
                return Resultado.CONCLUIDA;
            }
        }
        return Resultado.CHECKPOINT;
    }

    private static boolean foraDaTransacao() {
        return !TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isSynchronizationActive();
    }

    public record PlanoEvolucao(Posse posse, String banco, String origem, String pretendida,
            String digest, String atestado) {
    }

    public record PlanoRecuperacao(Posse posse, Preparado preparado, String atestado) {
        public PlanoRecuperacao {
            Objects.requireNonNull(preparado);
        }
    }

    /** Revalida a propriedade no despacho e condiciona o efeito à posse e à chave no destino. */
    public interface Evolucao {
        String aplicar(PlanoEvolucao plano, UUID despacho, BooleanSupplier vigente);
    }

    /** Consome somente o artefato verificado e exige criação exclusiva da localização candidata. */
    public interface Restauracao {
        String restaurar(PlanoRecuperacao plano, UUID despacho, BooleanSupplier vigente);
    }

    @FunctionalInterface
    private interface Efeito {
        String executar(UUID despacho, BooleanSupplier vigente);
    }

    public enum Resultado { INELEGIVEL, RECONCILIACAO, CHECKPOINT, CONCLUIDA }
}
