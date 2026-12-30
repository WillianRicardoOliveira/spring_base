package com.empresa.erp.core.contrato;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.organizacao.record.OrganizacaoDisponivelRecord;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

class IdentificadorJsonTest {
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final ContratoIdentificadores contrato = new ContratoIdentificadores();

    record Dados(@IdentificadorJson Long id, long totalElements) {}

    @BeforeEach
    void preparar() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void limpar() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void preservaConsumidorLegadoSemEmitirNumeroImpreciso() {
        assertThat(mapper.writeValueAsString(new Dados(42L, 7))).isEqualTo("{\"id\":42,\"totalElements\":7}");
        assertThat(mapper.readValue("{\"id\":42,\"totalElements\":7}", Dados.class).id()).isEqualTo(42L);

        var limite = new Dados(9_007_199_254_740_991L, 7);
        String numerico = "{\"id\":9007199254740991,\"totalElements\":7}";
        assertThat(mapper.writeValueAsString(limite)).isEqualTo(numerico);
        assertThat(mapper.readValue(numerico, Dados.class)).isEqualTo(limite);
        assertThat(mapper.readValue("{\"id\":\"9007199254740991\",\"totalElements\":7}", Dados.class))
                .isEqualTo(limite);

        assertThat(mapper.writeValueAsString(new Dados(9_007_199_254_740_992L, 7)))
                .isEqualTo("{\"id\":\"9007199254740992\",\"totalElements\":7}");
        assertThat(mapper.writeValueAsString(new Dados(Long.MAX_VALUE, 7))).contains("\"9223372036854775807\"");
        assertThatThrownBy(() -> mapper.readValue("{\"id\":9007199254740992,\"totalElements\":7}", Dados.class))
                .isInstanceOf(JacksonException.class);
        assertThatThrownBy(() -> mapper.readValue("{\"id\":\"9007199254740992\",\"totalElements\":7}", Dados.class))
                .isInstanceOf(JacksonException.class);
    }

    @ParameterizedTest
    @ValueSource(longs = {1L, 9007199254740991L, 9007199254740992L, 9007199254740993L, Long.MAX_VALUE})
    void preservaIdentidadeExataETotalNumerico(long id) {
        request.addHeader(IdentificadorJson.CABECALHO, "2");
        var organizacao = new OrganizacaoDisponivelRecord(id, "Teste");
        String json = mapper.writeValueAsString(organizacao);
        assertThat(json).contains("\"id\":\"" + id + "\"");
        assertThat(mapper.readValue(json, OrganizacaoDisponivelRecord.class)).isEqualTo(organizacao);
        assertThat(mapper.writeValueAsString(new Dados(id, 12))).contains("\"totalElements\":12");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "1.0", "true", "\"0\"", "\"-1\"", "\"+1\"", "\"01\"",
            "\" 1\"", "\"1e3\"", "\"9223372036854775808\""})
    void rejeitaEntradaNaoCanonica(String valor) {
        request.addHeader(IdentificadorJson.CABECALHO, "2");
        assertThatThrownBy(() -> mapper.readValue("{\"id\":" + valor + ",\"totalElements\":7}", Dados.class))
                .isInstanceOf(JacksonException.class);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.NullSource
    @ValueSource(strings = {"1", "2"})
    void negociaPrecisaoDoFiltroSemPerderVariacaoPorOrigem(String versao) throws NoSuchMethodException {
        if (versao != null) {
            request.addHeader(IdentificadorJson.CABECALHO, versao);
        }
        response.addHeader("Vary", "Origin");
        var metodo = new HandlerMethod(this, getClass().getDeclaredMethod("preparar"));
        request.setParameter("idUsuarioEmpresa", "9007199254740991");
        assertThat(contrato.preHandle(request, response, metodo)).isTrue();
        assertThat(response.getHeaders("Vary")).contains("Origin", IdentificadorJson.CABECALHO);
        response.reset();
        request.setParameter("idUsuarioEmpresa", "9007199254740993");
        if ("2".equals(versao)) {
            assertThat(contrato.preHandle(request, response, metodo)).isTrue();
        } else {
            assertThatThrownBy(() -> contrato.preHandle(request, response, metodo))
                    .isInstanceOf(ValidacaoException.class);
        }
        assertThat(response.getHeaders("Vary")).contains(IdentificadorJson.CABECALHO);
    }

    @ParameterizedTest
    @ValueSource(strings = {"3", "1,2", "2"})
    void rejeitaVersaoDesconhecidaOuAmbigua(String valor) throws NoSuchMethodException {
        request.addHeader(IdentificadorJson.CABECALHO, valor);
        if ("2".equals(valor)) {
            request.addHeader(IdentificadorJson.CABECALHO, "1");
        }
        var metodo = new HandlerMethod(this, getClass().getDeclaredMethod("preparar"));
        assertThatThrownBy(() -> contrato.preHandle(request, response, metodo))
                .isInstanceOf(ValidacaoException.class);
    }

    @Test
    void separaFiltroDeIdentidadeDaPaginacao() throws NoSuchMethodException {
        request.addHeader(IdentificadorJson.CABECALHO, "2");
        request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("id", "9007199254740993"));
        request.addParameter("page", "0");
        request.addParameter("idEmpresa", "1");
        var metodo = new HandlerMethod(this, getClass().getDeclaredMethod("preparar"));
        assertThat(contrato.preHandle(request, response, metodo)).isTrue();
        request.addParameter("idEmpresa", "2");
        assertThatThrownBy(() -> contrato.preHandle(request, response, metodo))
                .isInstanceOf(ValidacaoException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"01", "0", "9007199254740992", "9223372036854775808"})
    void impedeRotaLegadaInvalida(String valor) throws NoSuchMethodException {
        request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("tenantId", valor));
        var metodo = new HandlerMethod(this, getClass().getDeclaredMethod("preparar"));
        assertThatThrownBy(() -> contrato.preHandle(request, response, metodo))
                .isInstanceOf(ValidacaoException.class);
    }
}
