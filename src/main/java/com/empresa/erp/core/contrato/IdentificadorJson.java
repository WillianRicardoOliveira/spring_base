package com.empresa.erp.core.contrato;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.annotation.ElementType;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;

import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.annotation.JsonSerialize;

/** Apenas identificadores de transporte. Totais, revisões e grandezas mantêm o tipo original. */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@JacksonAnnotationsInside
@JsonSerialize(using = IdentificadorJson.Escrita.class)
@JsonDeserialize(using = IdentificadorJson.Leitura.class)
@Schema(type = "string", implementation = String.class, pattern = IdentificadorJson.PADRAO)
public @interface IdentificadorJson {
    String CABECALHO = "X-ERP-Contrato";
    String PADRAO = "^[1-9][0-9]{0,18}$";
    long MAXIMO_EXATO = 9_007_199_254_740_991L;

    final class Formato {
        private Formato() {}

        public static boolean textual() {
            return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes atributos
                    && "2".equals(atributos.getRequest().getHeader(CABECALHO));
        }

        public static long ler(String valor) {
            if (valor == null || !valor.matches(PADRAO)) {
                throw new NumberFormatException("Identificador inválido.");
            }
            return Long.parseLong(valor);
        }
    }

    final class Escrita extends ValueSerializer<Long> {
        @Override
        public void serialize(Long valor, JsonGenerator json, SerializationContext contexto) {
            if (Formato.textual() || valor > MAXIMO_EXATO || valor < -MAXIMO_EXATO) {
                json.writeString(valor.toString());
            } else {
                json.writeNumber(valor.longValue());
            }
        }
    }

    final class Leitura extends ValueDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser json, DeserializationContext contexto) {
            if (json.hasToken(JsonToken.VALUE_STRING)) {
                try {
                    long valor = Formato.ler(json.getString());
                    if (Formato.textual() || valor <= MAXIMO_EXATO) {
                        return valor;
                    }
                } catch (NumberFormatException e) {
                    return contexto.reportInputMismatch(Long.class, "Identificador decimal inválido.");
                }
            }
            if (!Formato.textual() && json.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                long valor = json.getLongValue();
                if (valor > 0 && valor <= MAXIMO_EXATO) {
                    return valor;
                }
            }
            return contexto.reportInputMismatch(Long.class, "Identificador inválido para a versão do contrato.");
        }
    }
}
