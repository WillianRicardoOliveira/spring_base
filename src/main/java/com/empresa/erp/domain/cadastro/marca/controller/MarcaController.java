package com.empresa.erp.domain.cadastro.marca.controller;

import java.util.List;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.marca.record.AtualizaMarcaRecord;
import com.empresa.erp.domain.cadastro.marca.record.DetalheMarcaRecord;
import com.empresa.erp.domain.cadastro.marca.record.ListaMarcaRecord;
import com.empresa.erp.domain.cadastro.marca.record.MarcaRecord;
import com.empresa.erp.domain.cadastro.marca.service.MarcaService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * Expõe os contratos REST de Marca e suas permissões.
 *
 * <p>As regras de negócio permanecem no serviço. Validações funcionais e conflitos de integridade utilizam o tratamento global de erros do ERP.</p>
 */
@RestController
@RequestMapping("/cadastro/marca")
@RequiredArgsConstructor
@Tag(name = "Marcas", description = "Cadastro de Marcas por organização.")
@SecurityRequirement(name = "bearer-key")
@ApiResponses({
    @ApiResponse(
            responseCode = "400",
            description = "Entrada inválida ou regra de negócio não atendida. Retorna status, erro e mensagem; erros de Bean Validation também incluem campos com campo e mensagem.",
            content = @Content(mediaType = "application/json", schema = @Schema(type = "object"))),
    @ApiResponse(
            responseCode = "401",
            description = "Autenticação ausente ou inválida.",
            content = @Content(mediaType = "application/json", schema = @Schema(type = "object"))),
    @ApiResponse(
            responseCode = "403",
            description = "Acesso negado à operação ou à organização.",
            content = @Content(mediaType = "application/json", schema = @Schema(type = "object"))),
    @ApiResponse(
            responseCode = "500",
            description = "Erro interno. Retorna status, erro e mensagem.",
            content = @Content(mediaType = "application/json", schema = @Schema(type = "object")))
})
public class MarcaController {

    private final MarcaService service;

    /**
     * Recebe os dados de cadastro e retorna a Marca criada.
     *
     * @param dados - Dados de cadastro da Marca.
     * @param uriBuilder - Construtor da URI do recurso.
     * @return Dados da Marca criada e localização do recurso.
     */
    @Operation(
            summary = "Cadastrar Marca",
            description = "Exige CADASTRO_MARCA_CRIAR. A Marca é criada como ATIVA.",
            parameters = @Parameter(name = "X-Organizacao-Id", in = ParameterIn.HEADER, required = true, description = "Organização atual, sujeita à validação de acesso.", schema = @Schema(type = "string", pattern = "^[1-9][0-9]{0,18}$")))
    @ApiResponses({
        @ApiResponse(
                responseCode = "201",
                description = "Marca cadastrada.",
                useReturnTypeSchema = true,
                headers = @Header(name = "Location", description = "URI da Marca criada.", schema = @Schema(type = "string", format = "uri"))),
        @ApiResponse(
                responseCode = "409",
                description = "Conflito de integridade com dados existentes.",
                content = @Content(mediaType = "application/json", schema = @Schema(type = "object")))
    })
    @PostMapping
    @PreAuthorize("hasAuthority('CADASTRO_MARCA_CRIAR')")
    public ResponseEntity<DetalheMarcaRecord> cadastrar(@RequestBody @Valid MarcaRecord dados, @Parameter(hidden = true) UriComponentsBuilder uriBuilder) {
        DetalheMarcaRecord marca = service.cadastrar(dados);
        return ResponseEntity.created(uriBuilder.path("/cadastro/marca/{id}").buildAndExpand(marca.id()).toUri()).body(marca);
    }

    /**
     * Retorna a página de Marcas correspondente à consulta.
     *
     * @param paginacao - Parâmetros de paginação e ordenação.
     * @param filtro - Trecho do Nome; opcional.
     * @param status - Situação obrigatória: ATIVO, INATIVO ou REMOVIDO.
     * @return Página de Marcas da organização atual.
     */
    @Operation(
            summary = "Listar e pesquisar Marcas",
            description = "Exige CADASTRO_MARCA_LISTAR. Pesquisa parcial pelo Nome sem diferenciar maiúsculas e minúsculas.",
            parameters = @Parameter(name = "X-Organizacao-Id", in = ParameterIn.HEADER, required = true, description = "Organização atual, sujeita à validação de acesso.", schema = @Schema(type = "string", pattern = "^[1-9][0-9]{0,18}$")))
    @ApiResponse(
            responseCode = "200",
            description = "Página de Marcas.",
            useReturnTypeSchema = true)
    @GetMapping
    @PreAuthorize("hasAuthority('CADASTRO_MARCA_LISTAR')")
    public ResponseEntity<Page<ListaMarcaRecord>> listar(
            @ParameterObject
            @PageableDefault(page = 0, size = 10, sort = "id", direction = Sort.Direction.DESC) Pageable paginacao,
            @Parameter(description = "Trecho do Nome; ausente ou vazio lista sem pesquisa.")
            @RequestParam(required = false) String filtro,
            @Parameter(description = "Situação obrigatória das Marcas.", required = true, schema = @Schema(allowableValues = {"ATIVO", "INATIVO", "REMOVIDO"}))
            @RequestParam StatusEnum status) {
        return ResponseEntity.ok(service.listar(paginacao, filtro, status));
    }

    /**
     * Disponibiliza as opções para associação no Cadastro de Produtos.
     *
     * @return Marcas ATIVAS da organização atual, ou lista vazia quando não houver opções.
     */
    @Operation(
            summary = "Consultar Marcas disponíveis",
            description = "Exige CADASTRO_PRODUTO_CRIAR ou CADASTRO_PRODUTO_EDITAR. Retorna somente Marcas ATIVAS da organização atual.",
            parameters = @Parameter(name = "X-Organizacao-Id", in = ParameterIn.HEADER, required = true, description = "Organização atual, sujeita à validação de acesso.", schema = @Schema(type = "string", pattern = "^[1-9][0-9]{0,18}$")))
    @ApiResponse(
            responseCode = "200",
            description = "Opções disponíveis; lista vazia quando não houver Marcas.",
            useReturnTypeSchema = true)
    @GetMapping("/opcoes")
    @PreAuthorize("hasAnyAuthority('CADASTRO_PRODUTO_CRIAR', 'CADASTRO_PRODUTO_EDITAR')")
    public ResponseEntity<List<ListaMarcaRecord>> listarOpcoes() {
        return ResponseEntity.ok(service.listarOpcoes());
    }

    /**
     * Retorna os dados de uma Marca da organização atual.
     *
     * @param id - Identificador da Marca.
     * @return Dados da Marca, incluindo situação e auditoria.
     */
    @Operation(
            summary = "Consultar Marca",
            description = "Exige CADASTRO_MARCA_DETALHAR. Permite consultar qualquer situação na organização atual. Marca inexistente ou de outra organização resulta em HTTP 400 sem distinguir a causa.",
            parameters = @Parameter(name = "X-Organizacao-Id", in = ParameterIn.HEADER, required = true, description = "Organização atual, sujeita à validação de acesso.", schema = @Schema(type = "string", pattern = "^[1-9][0-9]{0,18}$")))
    @ApiResponse(
            responseCode = "200",
            description = "Detalhes da Marca.",
            useReturnTypeSchema = true)
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('CADASTRO_MARCA_DETALHAR')")
    public ResponseEntity<DetalheMarcaRecord> detalhar(@Parameter(description = "Identificador da Marca.", required = true) @PathVariable Long id) {
        return ResponseEntity.ok(service.detalhar(id));
    }

    /**
     * Recebe os dados de alteração e retorna a Marca atualizada.
     *
     * @param dados - Dados de atualização da Marca.
     * @return Dados atualizados, incluindo situação e auditoria.
     */
    @Operation(
            summary = "Editar Marca",
            description = "Exige CADASTRO_MARCA_EDITAR. Atualiza os dados da Marca pertencente à organização atual.",
            parameters = @Parameter(name = "X-Organizacao-Id", in = ParameterIn.HEADER, required = true, description = "Organização atual, sujeita à validação de acesso.", schema = @Schema(type = "string", pattern = "^[1-9][0-9]{0,18}$")))
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Marca atualizada.",
                useReturnTypeSchema = true),
        @ApiResponse(
                responseCode = "409",
                description = "Conflito de integridade com dados existentes.",
                content = @Content(mediaType = "application/json", schema = @Schema(type = "object")))
    })
    @PutMapping
    @PreAuthorize("hasAuthority('CADASTRO_MARCA_EDITAR')")
    public ResponseEntity<DetalheMarcaRecord> atualizar(@RequestBody @Valid AtualizaMarcaRecord dados) {
        return ResponseEntity.ok(service.atualizar(dados));
    }

    /**
     * Solicita a inativação da Marca.
     *
     * @param id - Identificador da Marca.
     * @return Dados atualizados, incluindo situação e auditoria.
     */
    @Operation(
            summary = "Inativar Marca",
            description = "Exige CADASTRO_MARCA_EDITAR. Permite somente ATIVO para INATIVO.",
            parameters = @Parameter(name = "X-Organizacao-Id", in = ParameterIn.HEADER, required = true, description = "Organização atual, sujeita à validação de acesso.", schema = @Schema(type = "string", pattern = "^[1-9][0-9]{0,18}$")))
    @ApiResponse(
            responseCode = "200",
            description = "Marca inativada.",
            useReturnTypeSchema = true)
    @PutMapping("/{id}/inativar")
    @PreAuthorize("hasAuthority('CADASTRO_MARCA_EDITAR')")
    public ResponseEntity<DetalheMarcaRecord> inativar(@Parameter(description = "Identificador da Marca.", required = true) @PathVariable Long id) {
        return ResponseEntity.ok(service.inativar(id));
    }

    /**
     * Solicita a reativação de uma Marca INATIVA.
     *
     * @param id - Identificador da Marca.
     * @return Dados atualizados, incluindo situação e auditoria.
     */
    @Operation(
            summary = "Reativar Marca",
            description = "Exige CADASTRO_MARCA_EDITAR. Permite somente INATIVO para ATIVO; Marcas REMOVIDAS não podem ser reativadas.",
            parameters = @Parameter(name = "X-Organizacao-Id", in = ParameterIn.HEADER, required = true, description = "Organização atual, sujeita à validação de acesso.", schema = @Schema(type = "string", pattern = "^[1-9][0-9]{0,18}$")))
    @ApiResponse(
            responseCode = "200",
            description = "Marca reativada.",
            useReturnTypeSchema = true)
    @PutMapping("/{id}/reativar")
    @PreAuthorize("hasAuthority('CADASTRO_MARCA_EDITAR')")
    public ResponseEntity<DetalheMarcaRecord> reativar(@Parameter(description = "Identificador da Marca.", required = true) @PathVariable Long id) {
        return ResponseEntity.ok(service.reativar(id));
    }

    /**
     * Solicita a exclusão lógica da Marca.
     *
     * @param id - Identificador da Marca.
     * @return Resposta sem conteúdo.
     */
    @Operation(
            summary = "Excluir Marca",
            description = "Exige CADASTRO_MARCA_EXCLUIR. Solicita exclusão lógica com preservação do registro e auditoria.",
            parameters = @Parameter(name = "X-Organizacao-Id", in = ParameterIn.HEADER, required = true, description = "Organização atual, sujeita à validação de acesso.", schema = @Schema(type = "string", pattern = "^[1-9][0-9]{0,18}$")))
    @ApiResponse(
            responseCode = "204",
            description = "Marca excluída logicamente.",
            content = @Content)
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('CADASTRO_MARCA_EXCLUIR')")
    public ResponseEntity<Void> excluir(@Parameter(description = "Identificador da Marca.", required = true) @PathVariable Long id) {
        service.excluir(id);
        return ResponseEntity.noContent().build();
    }

}
