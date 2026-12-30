package com.empresa.erp.domain.estoque.controller;

import com.empresa.erp.core.contrato.IdentificadorJson;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel;
import com.empresa.erp.domain.estoque.service.EntradaEstoqueService;
import com.empresa.erp.domain.estoque.service.EntradaEstoqueService.EstabelecimentoParaEntrada;
import com.empresa.erp.domain.estoque.service.EntradaEstoqueService.ProdutoParaEntrada;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/estoque/entradas")
@RequiredArgsConstructor
public class EntradaEstoqueController {

    private final EntradaEstoqueService service;

    @GetMapping("/estabelecimentos")
    @PreAuthorize("isAuthenticated()")
    public List<EstabelecimentoParaEntrada> listarEstabelecimentos() {
        return service.listarEstabelecimentos();
    }

    @GetMapping("/produtos")
    @PreAuthorize("isAuthenticated()")
    public PaginaProdutos pesquisarProdutos(
            @RequestParam("idEstabelecimento") @Positive long idEstabelecimento,
            @RequestParam(name = "filtro", defaultValue = "") @Size(max = 100) String filtro,
            @RequestParam(name = "page", defaultValue = "0") @PositiveOrZero int pagina,
            @RequestParam(name = "size", defaultValue = "20") @Positive @Max(100) int tamanho) {
        var produtos = service.pesquisarProdutos(idEstabelecimento, filtro,
                PageRequest.of(pagina, tamanho, Sort.by("nome", "id")));
        return new PaginaProdutos(produtos.getContent(), produtos.getTotalElements(),
                produtos.getNumber(), produtos.getSize());
    }

    public record PaginaProdutos(List<ProdutoParaEntrada> content, long totalElements, int page, int size) {}

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public EntradaConfirmada registrar(@RequestBody @Valid DadosEntrada dados) {
        var movimento = service.registrar(dados.idEstabelecimento(), dados.idProduto(),
                new BigDecimal(dados.quantidade()), dados.chaveIdempotencia(), dados.referenciaOrigem());
        return new EntradaConfirmada(movimento);
    }

    @PostMapping("/{id}/estorno")
    @PreAuthorize("isAuthenticated()")
    public EstornoConfirmado estornar(@PathVariable("id") @Positive long id,
            @RequestBody @Valid DadosEstorno dados) {
        return new EstornoConfirmado(service.estornar(id, dados.chaveIdempotencia(), dados.motivo()));
    }

    public record DadosEstorno(
            @NotNull UUID chaveIdempotencia,
            @NotBlank @Size(max = 250) String motivo
    ) {}

    public record EstornoConfirmado(
            @IdentificadorJson Long id,
            @IdentificadorJson Long idMovimentoOriginal,
            @IdentificadorJson Long idEstabelecimento,
            @IdentificadorJson Long idProduto,
            @IdentificadorJson Long idUnidadeMedida,
            String quantidade,
            String motivoEstorno,
            LocalDateTime registradoEm
    ) {
        private EstornoConfirmado(MovimentoEstoqueModel movimento) {
            this(movimento.getId(), movimento.getIdMovimentoOriginal(), movimento.getIdEstabelecimento(),
                    movimento.getIdProduto(), movimento.getIdUnidadeMedida(), movimento.getQuantidade().toPlainString(),
                    movimento.getMotivoEstorno(), movimento.getRegistradoEm());
        }
    }

    public record DadosEntrada(
            @NotNull @Positive @IdentificadorJson Long idEstabelecimento,
            @NotNull @Positive @IdentificadorJson Long idProduto,
            @NotBlank @Pattern(regexp = "[0-9]{1,13}(\\.[0-9]{1,6})?") String quantidade,
            @NotNull UUID chaveIdempotencia,
            @NotBlank @Size(max = 160) String referenciaOrigem
    ) {}

    public record EntradaConfirmada(
            @IdentificadorJson Long id,
            @IdentificadorJson Long idEstabelecimento,
            @IdentificadorJson Long idProduto,
            @IdentificadorJson Long idUnidadeMedida,
            String quantidade,
            String referenciaOrigem,
            LocalDateTime registradoEm
    ) {
        private EntradaConfirmada(MovimentoEstoqueModel movimento) {
            this(movimento.getId(), movimento.getIdEstabelecimento(), movimento.getIdProduto(),
                    movimento.getIdUnidadeMedida(), movimento.getQuantidade().toPlainString(),
                    movimento.getReferenciaOrigem(), movimento.getRegistradoEm());
        }
    }
}
