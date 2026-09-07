package com.empresa.erp.domain.configuracao.pais.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.pais.model.PaisModel;
import com.empresa.erp.domain.configuracao.pais.repository.PaisRepository;
import com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.repository.PaisTipoDocumentoFiscalRepository;
import com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.record.ListaTipoDocumentoFiscalRecord;

@ExtendWith(MockitoExtension.class)
class PaisServiceTest {

    @Mock
    private PaisRepository repository;

    @Mock
    private PaisTipoDocumentoFiscalRepository
            paisTipoDocumentoFiscalRepository;

    @InjectMocks
    private PaisService service;

    @Test
    @DisplayName("Deve listar paises ativos ordenados por nome")
    void deveListarPaisesAtivosOrdenadosPorNome() {
        var brasil =
                new PaisModel(
                        "BR",
                        "Brasil"
                );

        var paraguai =
                new PaisModel(
                        "PY",
                        "Paraguai"
                );

        when(repository.findAllByStatusOrderByNomeAsc(
                StatusEnum.ATIVO
        )).thenReturn(
                List.of(
                        brasil,
                        paraguai
                )
        );

        var resultado =
                service.listar();

        assertThat(resultado)
                .hasSize(2);

        assertThat(resultado)
                .extracting("codigo")
                .containsExactly(
                        "BR",
                        "PY"
                );

        assertThat(resultado)
                .extracting("nome")
                .containsExactly(
                        "Brasil",
                        "Paraguai"
                );

        verify(repository)
                .findAllByStatusOrderByNomeAsc(
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName(
            "Deve listar tipos de documento fiscal ativos por pais"
    )
    void deveListarTiposDocumentoFiscalAtivosPorPais() {
        var tiposDocumentoFiscal =
                List.of(
                        new ListaTipoDocumentoFiscalRecord(
                                "CNPJ",
                                "CNPJ"
                        )
                );

        when(repository.existsByCodigoAndStatus(
                "BR",
                StatusEnum.ATIVO
        )).thenReturn(true);

        when(paisTipoDocumentoFiscalRepository
                .listarPorPaisEStatus(
                        "BR",
                        StatusEnum.ATIVO
                )
        ).thenReturn(tiposDocumentoFiscal);

        var resultado =
                service.listarTiposDocumentoFiscal(
                        " br "
                );

        assertThat(resultado)
                .hasSize(1);

        assertThat(resultado)
                .extracting("codigo")
                .containsExactly("CNPJ");

        assertThat(resultado)
                .extracting("nome")
                .containsExactly("CNPJ");

        verify(repository)
                .existsByCodigoAndStatus(
                        "BR",
                        StatusEnum.ATIVO
                );

        verify(paisTipoDocumentoFiscalRepository)
                .listarPorPaisEStatus(
                        "BR",
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName(
            "Nao deve listar tipos de documento fiscal para pais inexistente ou inativo"
    )
    void naoDeveListarTiposDocumentoFiscalParaPaisInexistenteOuInativo() {
        when(repository.existsByCodigoAndStatus(
                "ZZ",
                StatusEnum.ATIVO
        )).thenReturn(false);

        assertThatThrownBy(() ->
                service.listarTiposDocumentoFiscal(
                        " zz "
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Pais nao encontrado ou inativo."
                );

        verify(repository)
                .existsByCodigoAndStatus(
                        "ZZ",
                        StatusEnum.ATIVO
                );

        verify(paisTipoDocumentoFiscalRepository, never())
                .listarPorPaisEStatus(
                        "ZZ",
                        StatusEnum.ATIVO
                );
    }
}