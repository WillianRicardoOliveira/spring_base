package com.empresa.erp.domain.acesso.abrangencia.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

@ExtendWith(MockitoExtension.class)
class RegistroTratadoresAbrangenciaTest {

    @Mock
    private TratadorAbrangencia tratadorEmpresa;

    @Mock
    private TratadorAbrangencia tratadorOrganizacao;

    @Test
    @DisplayName("Não deve encaminhar referência de tipo não registrado")
    void naoDeveEncaminharReferenciaDeTipoNaoRegistrado() {
        when(tratadorEmpresa.tipo())
                .thenReturn("EMPRESA");

        var registro = new RegistroTratadoresAbrangencia(
                List.of(tratadorEmpresa)
        );

        var referencia = new ReferenciaAbrangencia(
                10L,
                "TIPO_NAO_REGISTRADO",
                30L
        );

        assertThatThrownBy(() ->
                registro.validarAlvo(referencia)
        ).isInstanceOf(ValidacaoException.class);

        verify(tratadorEmpresa, never())
                .validarAlvo(any());
    }

    @Test
    @DisplayName("Deve encaminhar referência somente ao tratador correspondente")
    void deveEncaminharReferenciaSomenteAoTratadorCorrespondente() {
        when(tratadorOrganizacao.tipo())
                .thenReturn("ORGANIZACAO");

        when(tratadorEmpresa.tipo())
                .thenReturn("EMPRESA");

        var registro = new RegistroTratadoresAbrangencia(
                List.of(
                        tratadorOrganizacao,
                        tratadorEmpresa
                )
        );

        var referencia = new ReferenciaAbrangencia(
                10L,
                "EMPRESA",
                30L
        );

        registro.validarAlvo(referencia);

        verify(tratadorEmpresa)
                .validarAlvo(referencia);

        verify(tratadorOrganizacao, never())
                .validarAlvo(any());
    }

    @Test
    @DisplayName("Não deve registrar dois tratadores para o mesmo tipo")
    void naoDeveRegistrarDoisTratadoresParaOMesmoTipo() {
        when(tratadorEmpresa.tipo())
                .thenReturn("EMPRESA");

        when(tratadorOrganizacao.tipo())
                .thenReturn("EMPRESA");

        assertThatThrownBy(() ->
                new RegistroTratadoresAbrangencia(
                        List.of(
                                tratadorEmpresa,
                                tratadorOrganizacao
                        )
                )
        ).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Não deve registrar tratador com código de tipo nulo")
    void naoDeveRegistrarTratadorComCodigoDeTipoNulo() {
        when(tratadorEmpresa.tipo())
                .thenReturn(null);

        assertThatThrownBy(() ->
                new RegistroTratadoresAbrangencia(
                        List.of(tratadorEmpresa)
                )
        ).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "empresa",
            "1EMPRESA",
            "EMPRESA-01",
            "ABCDEFGHIJKLMNOPQRSTUVWXYZABCDEFGHIJKLMNOPQRSTUVWXY"
    })
    @DisplayName("Não deve registrar tratador com formato de tipo inválido")
    void naoDeveRegistrarTratadorComFormatoDeTipoInvalido(
            String tipo
    ) {
        when(tratadorEmpresa.tipo())
                .thenReturn(tipo);

        assertThatThrownBy(() ->
                new RegistroTratadoresAbrangencia(
                        List.of(tratadorEmpresa)
                )
        ).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "A",
            "EMPRESA_01",
            "ABCDEFGHIJKLMNOPQRSTUVWXYZABCDEFGHIJKLMNOPQRSTUVWX"
    })
    @DisplayName("Deve registrar tratador com formato de tipo válido")
    void deveRegistrarTratadorComFormatoDeTipoValido(
            String tipo
    ) {
        when(tratadorEmpresa.tipo())
                .thenReturn(tipo);

        var registro = new RegistroTratadoresAbrangencia(
                List.of(tratadorEmpresa)
        );

        var referencia = new ReferenciaAbrangencia(
                10L,
                tipo,
                30L
        );

        registro.validarAlvo(referencia);

        verify(tratadorEmpresa)
                .validarAlvo(referencia);
    }

    @Test
    @DisplayName("Não deve encaminhar referência de abrangência nula")
    void naoDeveEncaminharReferenciaAbrangenciaNula() {
        when(tratadorEmpresa.tipo())
                .thenReturn("EMPRESA");

        var registro = new RegistroTratadoresAbrangencia(
                List.of(tratadorEmpresa)
        );

        assertThatThrownBy(() ->
                registro.validarAlvo(null)
        ).isInstanceOf(ValidacaoException.class);

        verify(tratadorEmpresa, never())
                .validarAlvo(any());
    }

    @Test
    @DisplayName("Deve propagar a falha do tratador de abrangência")
    void devePropagarFalhaDoTratadorDeAbrangencia() {
        when(tratadorEmpresa.tipo())
                .thenReturn("EMPRESA");

        var registro = new RegistroTratadoresAbrangencia(
                List.of(tratadorEmpresa)
        );

        var referencia = new ReferenciaAbrangencia(
                10L,
                "EMPRESA",
                30L
        );

        var falha = new ValidacaoException(
                "Alvo da abrangencia indisponivel."
        );

        doThrow(falha)
                .when(tratadorEmpresa)
                .validarAlvo(referencia);

        assertThatThrownBy(() ->
                registro.validarAlvo(referencia)
        ).isSameAs(falha);

        verify(tratadorEmpresa)
                .validarAlvo(referencia);
    }

    @Test
    @DisplayName("Deve encaminhar referência de organização somente ao tratador correspondente")
    void deveEncaminharReferenciaDeOrganizacaoSomenteAoTratadorCorrespondente() {
        when(tratadorOrganizacao.tipo())
                .thenReturn("ORGANIZACAO");

        when(tratadorEmpresa.tipo())
                .thenReturn("EMPRESA");

        var registro = new RegistroTratadoresAbrangencia(
                List.of(
                        tratadorOrganizacao,
                        tratadorEmpresa
                )
        );

        Long idOrganizacao = 10L;

        var referencia = new ReferenciaAbrangencia(
                idOrganizacao,
                "ORGANIZACAO",
                idOrganizacao
        );

        registro.validarAlvo(referencia);

        verify(tratadorOrganizacao)
                .validarAlvo(referencia);

        verify(tratadorEmpresa, never())
                .validarAlvo(any());
    }
}
