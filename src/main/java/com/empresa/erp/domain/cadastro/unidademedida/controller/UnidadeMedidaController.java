package com.empresa.erp.domain.cadastro.unidademedida.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.cadastro.unidademedida.record.ListaUnidadeMedidaRecord;
import com.empresa.erp.domain.cadastro.unidademedida.service.UnidadeMedidaService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/**
 * Disponibiliza a consulta de Unidades de Medida da organização atual.
 *
 * <p>Os critérios de disponibilidade são aplicados pelo serviço.</p>
 */
@RestController
@RequestMapping("/cadastro/unidade-medida")
@RequiredArgsConstructor
@Tag(name = "Unidades de Medida")
@SecurityRequirement(name = "bearer-key")
public class UnidadeMedidaController {

    private final UnidadeMedidaService service;

    /**
     * Consulta as unidades disponíveis para novas associações.
     *
     * @return unidades ATIVAS da organização atual, ordenadas por código
     */
    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(
            summary = "Consultar Unidades de Medida disponíveis",
            description = "Retorna somente unidades ATIVAS da organização atual. "
                    + "Sem opções disponíveis, retorna lista vazia.")
    @Parameter(
            name = "X-Organizacao-Id",
            in = ParameterIn.HEADER,
            required = true,
            description = "Organização atual, sujeita à validação de acesso.",
            schema = @Schema(type = "integer", format = "int64"))
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Lista de unidades disponíveis.",
                useReturnTypeSchema = true),
        @ApiResponse(
                responseCode = "400",
                description = "Contexto organizacional ausente ou inválido, "
                        + "conforme o tratamento existente.",
                content = @Content(
                        mediaType = "application/json",
                        schema = @Schema(type = "object"))),
        @ApiResponse(
                responseCode = "401",
                description = "Autenticação ausente ou inválida.",
                content = @Content(
                        mediaType = "application/json",
                        schema = @Schema(type = "object"))),
        @ApiResponse(
                responseCode = "403",
                description = "Acesso à organização negado.",
                content = @Content(
                        mediaType = "application/json",
                        schema = @Schema(type = "object")))
    })
    public ResponseEntity<List<ListaUnidadeMedidaRecord>> listar() {
        return ResponseEntity.ok(service.listar());
    }
}
