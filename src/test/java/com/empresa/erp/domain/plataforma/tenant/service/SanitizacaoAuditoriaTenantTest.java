package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import com.empresa.erp.core.exception.TratarErros;

class SanitizacaoAuditoriaTenantTest {
    @Test
    void respostaNaoEcoaValoresOuMensagensDeCamposSensiveis() {
        String marcador = "dado-ficticio-que-nao-deve-ser-exposto";
        var erros = new BeanPropertyBindingResult(new Object(), "consulta");
        for (String campo : java.util.List.of("senha", "accessToken", "credencial", "referenciaSegredo", "email", "cpf")) {
            erros.addError(new FieldError("consulta", campo, marcador, false, null, null, marcador));
        }
        var resposta = new TratarErros().tratarErro400(new MethodArgumentNotValidException(null, erros));
        assertEquals(400, resposta.getStatusCode().value());
        String corpo = String.valueOf(resposta.getBody());
        assertTrue(corpo.contains("Valor invalido"));
        assertFalse(corpo.contains(marcador));
    }
    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    void alertaOperacionalEmiteApenasCategoriaEContadores() {
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("erp.dpt.operacao.alertas");
        var appender = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            new DestinoAlertaEncerramentoTenant().encaminhar(new ObservadorFilaEncerramentoTenant.AlertaFila(
                    ObservadorFilaEncerramentoTenant.CategoriaAlerta.INDISPONIBILIDADE, 7L, 3L));
            assertEquals(1, appender.list.size());
            var evento = appender.list.get(0);
            assertEquals("ocorrencia=ALERTA_ENCERRAMENTO categoria=INDISPONIBILIDADE total=7 limite=3",
                    evento.getFormattedMessage());
            assertNull(evento.getThrowableProxy());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
