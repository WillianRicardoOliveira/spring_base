package com.empresa.erp.domain.acesso.abrangencia.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.only;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;

@ExtendWith(MockitoExtension.class)
class ValidacaoAbrangenciaServiceTest {

    @Mock
    private ContextoOrganizacao contextoOrganizacao;

    @Mock
    private RegistroTratadoresAbrangencia registroTratadores;

    @InjectMocks
    private ValidacaoAbrangenciaService service;

    @Test
    @DisplayName("Deve negar acesso a recurso de outra organização")
    void deveNegarAcessoARecursoDeOutraOrganizacao() {
        Long idOrganizacaoContexto = 10L;
        Long idOrganizacaoRecurso = 20L;
        Long idEmpresa = 30L;

        var referencia = new ReferenciaAbrangencia(
                idOrganizacaoRecurso,
                "EMPRESA",
                idEmpresa
        );

        when(contextoOrganizacao.getIdOrganizacao())
                .thenReturn(idOrganizacaoContexto);

        assertThatThrownBy(() ->
                service.validarAlvoNoContexto(referencia)
        ).isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(registroTratadores);
    }

    @Test
    @DisplayName("Deve validar recurso da organização do contexto")
    void deveValidarRecursoDaOrganizacaoDoContexto() {
        long idOrganizacao = 1000L;
        Long idEmpresa = 30L;

        var referencia = new ReferenciaAbrangencia(
                idOrganizacao,
                "EMPRESA",
                idEmpresa
        );

        when(contextoOrganizacao.getIdOrganizacao())
                .thenReturn(idOrganizacao);

        service.validarAlvoNoContexto(referencia);

        verify(registroTratadores, only())
                .validarAlvo(referencia);
    }

    @Test
    @DisplayName("Não deve aceitar referência de abrangência nula")
    void naoDeveAceitarReferenciaAbrangenciaNula() {
        assertThatThrownBy(() ->
                service.validarAlvoNoContexto(null)
        ).isInstanceOf(ValidacaoException.class);

        verifyNoInteractions(
                contextoOrganizacao,
                registroTratadores
        );
    }

    @Test
    @DisplayName("Deve propagar a falha do registro de tratadores")
    void devePropagarFalhaDoRegistroDeTratadores() {
        Long idOrganizacao = 10L;
        Long idEmpresa = 30L;

        var referencia = new ReferenciaAbrangencia(
                idOrganizacao,
                "EMPRESA",
                idEmpresa
        );

        var falha = new ValidacaoException(
                "Alvo da abrangencia indisponivel."
        );

        when(contextoOrganizacao.getIdOrganizacao())
                .thenReturn(idOrganizacao);

        doThrow(falha)
                .when(registroTratadores)
                .validarAlvo(referencia);

        assertThatThrownBy(() ->
                service.validarAlvoNoContexto(referencia)
        ).isSameAs(falha);

        verify(registroTratadores)
                .validarAlvo(referencia);
    }

    @Test
    @DisplayName("Não deve validar recurso sem organização no contexto")
    void naoDeveValidarRecursoSemOrganizacaoNoContexto() {
        Long idOrganizacao = 10L;
        Long idEmpresa = 30L;

        var referencia = new ReferenciaAbrangencia(
                idOrganizacao,
                "EMPRESA",
                idEmpresa
        );

        var falha = new ValidacaoException(
                "Organizacao nao informada."
        );

        when(contextoOrganizacao.getIdOrganizacao())
                .thenThrow(falha);

        assertThatThrownBy(() ->
                service.validarAlvoNoContexto(referencia)
        ).isSameAs(falha);

        verifyNoInteractions(registroTratadores);
    }
}
