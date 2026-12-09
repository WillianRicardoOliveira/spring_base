package com.empresa.erp.domain.plataforma.tenant.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Destino local opt-in para roteamento operacional pelo sistema de logs já utilizado. */
@Component
@ConditionalOnProperty(prefix = "app.tenant.encerramento.observabilidade", name = "encaminhar-logger",
        havingValue = "true")
public class DestinoAlertaEncerramentoTenant {

    private static final Logger OPERACAO = LoggerFactory.getLogger("erp.dpt.operacao.alertas");

    @EventListener
    public void encaminhar(ObservadorFilaEncerramentoTenant.AlertaFila alerta) {
        OPERACAO.warn("ocorrencia=ALERTA_ENCERRAMENTO categoria={} total={} limite={}",
                alerta.categoria(), alerta.total(), alerta.limite());
    }
}
