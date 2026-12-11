package com.empresa.erp.domain.cadastro.produto.controller;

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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import com.empresa.erp.domain.cadastro.produto.record.AtualizaProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.DetalheProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.ListaProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.ProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.service.ProdutoService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;

/**
 * Expõe as operações REST de Produtos, validando as entradas e as permissões.
 *
 * <p>As regras de negócio e o contexto organizacional são tratados pelo serviço.</p>
 */
@RestController
@RequestMapping("/cadastro/produto")
@RequiredArgsConstructor
@Tag(name = "Produtos", description = "Cadastro de produtos por organização.")
@SecurityRequirement(name = "bearer-key")
@ApiResponses({
    @ApiResponse(
            responseCode = "400",
            description = "Entrada inválida ou regra de negócio não atendida. "
                    + "Retorna status, erro e mensagem; erros de Bean Validation "
                    + "também incluem campos com campo e mensagem.",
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
            description = "Acesso negado à operação ou ao contexto organizacional.",
            content = @Content(
                    mediaType = "application/json",
                    schema = @Schema(type = "object"))),
    @ApiResponse(
            responseCode = "500",
            description = "Erro interno. Retorna status, erro e mensagem.",
            content = @Content(
                    mediaType = "application/json",
                    schema = @Schema(type = "object")))
})
public class ProdutoController {

    private final ProdutoService service;

    /**
     * Recebe os dados de cadastro e retorna o produto criado.
     *
     * @param dados dados de entrada
     * @param uriBuilder construtor da URI do recurso
     * @return detalhes do produto e localização do recurso criado
     */
    @Operation(
            summary = "Cadastrar produto",
            description = "Exige CADASTRO_PRODUTO_CRIAR. A Unidade de Medida "
                    + "deve estar ATIVA e pertencer à organização atual.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "201",
                description = "Produto cadastrado.",
                useReturnTypeSchema = true,
                headers = @Header(
                        name = "Location",
                        description = "URI do produto criado.",
                        schema = @Schema(type = "string", format = "uri"))),
        @ApiResponse(
                responseCode = "409",
                description = "Conflito de integridade com dados existentes.",
                content = @Content(
                        mediaType = "application/json",
                        schema = @Schema(type = "object")))
    })
    @PostMapping
    @PreAuthorize("hasAuthority('CADASTRO_PRODUTO_CRIAR')")
    public ResponseEntity<DetalheProdutoRecord> cadastrar(@RequestBody @Valid ProdutoRecord dados,
            @Parameter(hidden = true) UriComponentsBuilder uriBuilder) {
        var produto = service.cadastrar(dados);
        return ResponseEntity.created(uriBuilder.path("/cadastro/produto/{id}")
                .buildAndExpand(produto.getId()).toUri()).body(new DetalheProdutoRecord(produto));
    }

    /**
     * Retorna a página de produtos correspondente à consulta.
     *
     * @param paginacao parâmetros de paginação e ordenação
     * @param filtro código exato ou trecho do nome
     * @return página de produtos
     */
    @Operation(
            summary = "Listar e pesquisar produtos",
            description = "Exige CADASTRO_PRODUTO_LISTAR. Retorna produtos ATIVOS "
                    + "da organização atual. Pesquisa por código exato ou nome "
                    + "parcial, sem diferenciar maiúsculas e minúsculas no nome.")
    @ApiResponse(
            responseCode = "200",
            description = "Página de produtos.",
            useReturnTypeSchema = true)
    @GetMapping
    @PreAuthorize("hasAuthority('CADASTRO_PRODUTO_LISTAR')")
    public ResponseEntity<Page<ListaProdutoRecord>> listar(
            @ParameterObject
            @PageableDefault(page = 0, size = 10, sort = "id", direction = Sort.Direction.DESC) Pageable paginacao,
            @Parameter(
                    description = "Código exato ou trecho do nome, a partir de "
                            + "um caractere. Ausente ou vazio retorna a listagem.")
            String filtro) {
        return ResponseEntity.ok(service.listar(paginacao, filtro));
    }

    /**
     * Retorna os detalhes do produto disponível na organização atual.
     *
     * @param id identificador do produto
     * @return detalhes, Unidade de Medida e auditoria
     */
    @Operation(
            summary = "Consultar produto",
            description = "Exige CADASTRO_PRODUTO_DETALHAR. Produto inexistente, "
                    + "removido ou de outra organização resulta em HTTP 400, "
                    + "conforme o tratamento existente.")
    @ApiResponse(
            responseCode = "200",
            description = "Detalhes do produto.",
            useReturnTypeSchema = true)
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('CADASTRO_PRODUTO_DETALHAR')")
    public ResponseEntity<DetalheProdutoRecord> detalhar(
            @Parameter(description = "Identificador do produto.", required = true)
            @PathVariable Long id) {
        return ResponseEntity.ok(service.detalhar(id));
    }

    /**
     * Recebe os dados de edição e retorna o estado atualizado.
     *
     * @param dados dados de edição
     * @return detalhes atualizados do produto
     */
    @Operation(
            summary = "Editar produto",
            description = "Exige CADASTRO_PRODUTO_EDITAR. Preserva código e "
                    + "organização. Ao trocar a Unidade de Medida, a nova unidade "
                    + "deve estar ATIVA e pertencer à organização atual. "
                    + "Sem troca, preserva o vínculo existente.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Produto atualizado.",
                useReturnTypeSchema = true),
        @ApiResponse(
                responseCode = "409",
                description = "Conflito de integridade com dados existentes.",
                content = @Content(
                        mediaType = "application/json",
                        schema = @Schema(type = "object")))
    })
    @PutMapping
    @PreAuthorize("hasAuthority('CADASTRO_PRODUTO_EDITAR')")
    public ResponseEntity<DetalheProdutoRecord> atualizar(@RequestBody @Valid AtualizaProdutoRecord dados) {
        return ResponseEntity.ok(service.atualizar(dados));
    }

    @Operation(summary = "Habilita o controle de estoque do produto")
    @PutMapping("/{id}/estoque/habilitacao")
    @PreAuthorize("hasAuthority('CADASTRO_PRODUTO_EDITAR')")
    public ResponseEntity<Void> habilitarEstoque(@PathVariable @Positive Long id) {
        service.habilitarEstoque(id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Solicita a exclusão lógica do produto.
     *
     * @param id identificador do produto
     * @return resposta sem conteúdo
     */
    @Operation(
            summary = "Excluir produto",
            description = "Exige CADASTRO_PRODUTO_EXCLUIR. Realiza exclusão lógica "
                    + "com auditoria, preservando o registro e seu código.")
    @ApiResponse(
            responseCode = "204",
            description = "Produto excluído logicamente.",
            content = @Content)
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('CADASTRO_PRODUTO_EXCLUIR')")
    public ResponseEntity<Void> excluir(
            @Parameter(description = "Identificador do produto.", required = true)
            @PathVariable Long id) {
        service.excluir(id);
        return ResponseEntity.noContent().build();
    }
}
