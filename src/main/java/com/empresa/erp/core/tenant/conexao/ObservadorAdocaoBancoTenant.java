package com.empresa.erp.core.tenant.conexao;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository.IntencaoEfeito;

/** Escopo fixo para evidencias de adocao no ambiente permanente de desenvolvimento. */
final class ObservadorAdocaoBancoTenant {
    static final UUID INSTANCIA = UUID.fromString("9ad6808a-f33d-11f1-bc95-f854f684813e");
    private static final Set<String> BANCOS = Set.of("erp_dpt_dev_a", "erp_dpt_dev_b");

    boolean destinoPermitido(String host, int porta, UUID instancia, String banco) {
        return "127.0.0.1".equals(host) && porta == 63268 && INSTANCIA.equals(instancia)
                && banco != null && BANCOS.contains(banco);
    }

    boolean correspondeAoDespacho(RegistroObservacaoProvisionamento.Evidencia prova,
            Identidade identidade, IntencaoEfeito intencao, String endereco, int porta,
            long servidorId, String banco, Instant agora) {
        return prova != null && identidade != null && intencao != null && agora != null
                && identidade.etapa() == Etapa.CRIAR_BANCO
                && prova.comprovacao() == RegistroObservacaoProvisionamento.Comprovacao.ADOCAO_CONFIRMADA
                && prova.corresponde(identidade, agora)
                && prova.servidorId() == servidorId && prova.banco().equals(banco)
                && destinoPermitido(endereco, porta, prova.servidorUuid(), banco)
                && intencao.vinculadaAdocao(identidade, servidorId, prova.servidorUuid(), banco)
                && intencao.chave().equals(prova.chaveIntencao())
                && intencao.geracao() == prova.geracaoDespacho()
                && prova.atestadoEm().isAfter(intencao.ocorridoEm());
    }
}
