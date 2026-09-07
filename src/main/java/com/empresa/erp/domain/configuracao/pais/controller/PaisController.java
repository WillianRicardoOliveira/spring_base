package com.empresa.erp.domain.configuracao.pais.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.configuracao.pais.record.ListaPaisRecord;
import com.empresa.erp.domain.configuracao.pais.service.PaisService;
import com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.record.ListaTipoDocumentoFiscalRecord;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/configuracao/pais")
@RequiredArgsConstructor
public class PaisController {

    private final PaisService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<ListaPaisRecord>> listar() {
        return ResponseEntity.ok(
                service.listar()
        );
    }

    @GetMapping("/{codigo}/tipos-documento-fiscal")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<ListaTipoDocumentoFiscalRecord>>
            listarTiposDocumentoFiscal(
                    @PathVariable String codigo
            ) {

        return ResponseEntity.ok(
                service.listarTiposDocumentoFiscal(
                        codigo
                )
        );
    }
}