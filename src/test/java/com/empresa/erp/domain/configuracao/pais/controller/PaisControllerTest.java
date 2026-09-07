package com.empresa.erp.domain.configuracao.pais.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.empresa.erp.domain.configuracao.pais.record.ListaPaisRecord;
import com.empresa.erp.domain.configuracao.pais.service.PaisService;
import com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.record.ListaTipoDocumentoFiscalRecord;

class PaisControllerTest {

    private MockMvc mockMvc;

    private PaisService service;

    @BeforeEach
    void setUp() {
        service = org.mockito.Mockito.mock(
                PaisService.class
        );

        mockMvc = MockMvcBuilders
                .standaloneSetup(
                        new PaisController(service)
                )
                .build();
    }

    @Test
    @DisplayName("Deve listar paises")
    void deveListarPaises() throws Exception {
        var paises = List.of(
                new ListaPaisRecord(
                        "BR",
                        "Brasil"
                ),
                new ListaPaisRecord(
                        "PY",
                        "Paraguai"
                )
        );

        when(service.listar())
                .thenReturn(paises);

        mockMvc.perform(
                        get("/configuracao/pais")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].codigo").value("BR"))
                .andExpect(jsonPath("$[0].nome").value("Brasil"))
                .andExpect(jsonPath("$[1].codigo").value("PY"))
                .andExpect(jsonPath("$[1].nome").value("Paraguai"));

        verify(service)
                .listar();
    }

    @Test
    @DisplayName(
            "Deve listar tipos de documento fiscal por pais"
    )
    void deveListarTiposDocumentoFiscalPorPais()
            throws Exception {

        var tiposDocumentoFiscal =
                List.of(
                        new ListaTipoDocumentoFiscalRecord(
                                "CNPJ",
                                "CNPJ"
                        )
                );

        when(service.listarTiposDocumentoFiscal(
                "BR"
        )).thenReturn(tiposDocumentoFiscal);

        mockMvc.perform(
                        get("/configuracao/pais/BR/tipos-documento-fiscal")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].codigo").value("CNPJ"))
                .andExpect(jsonPath("$[0].nome").value("CNPJ"));

        verify(service)
                .listarTiposDocumentoFiscal(
                        "BR"
                );
    }
}