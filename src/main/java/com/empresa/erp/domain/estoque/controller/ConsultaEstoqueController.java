package com.empresa.erp.domain.estoque.controller;

import com.empresa.erp.core.contrato.IdentificadorJson;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel;
import com.empresa.erp.domain.estoque.service.ConsultaEstoqueService;
import com.empresa.erp.domain.estoque.service.ConsultaEstoqueService.MovimentoHistorico;
import com.empresa.erp.domain.estoque.service.SelecaoEstoqueService.EstabelecimentoSelecionavel;
import com.empresa.erp.domain.estoque.service.SelecaoEstoqueService.ProdutoSelecionavel;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/estoque")
@RequiredArgsConstructor
public class ConsultaEstoqueController {

    private final ConsultaEstoqueService service;

    @GetMapping("/estabelecimentos")
    @PreAuthorize("isAuthenticated()")
    public List<EstabelecimentoSelecionavel> listarEstabelecimentos() {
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

    public record PaginaProdutos(List<ProdutoSelecionavel> content, long totalElements, int page, int size) {}

    @GetMapping("/saldo")
    @PreAuthorize("isAuthenticated()")
    public SaldoResposta consultarSaldo(
            @RequestParam("idEstabelecimento") @Positive long idEstabelecimento,
            @RequestParam("idProduto") @Positive long idProduto) {
        var saldo = service.consultarSaldo(idEstabelecimento, idProduto);
        return new SaldoResposta(saldo.idEstabelecimento(), saldo.idProduto(),
                saldo.idUnidadeMedida(), saldo.codigoUnidadeMedida(), saldo.saldoFisico().toPlainString());
    }

    @GetMapping("/movimentos")
    @PreAuthorize("isAuthenticated()")
    public PaginaMovimentos consultarHistorico(
            @RequestParam("idEstabelecimento") @Positive long idEstabelecimento,
            @RequestParam("idProduto") @Positive long idProduto,
            @RequestParam(name = "referencia", required = false) @Size(max = 160) String referencia,
            @RequestParam(name = "dataInicial", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicial,
            @RequestParam(name = "dataFinal", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFinal,
            @RequestParam(name = "page", defaultValue = "0") @PositiveOrZero int pagina,
            @RequestParam(name = "size", defaultValue = "20") @Positive @Max(100) int tamanho) {
        var historico = service.consultarHistorico(idEstabelecimento, idProduto, referencia, dataInicial, dataFinal,
                PageRequest.of(pagina, tamanho));
        return new PaginaMovimentos(historico.map(MovimentoResposta::new).getContent(),
                historico.getTotalElements(), historico.getNumber(), historico.getSize());
    }

    public record PaginaMovimentos(
            List<MovimentoResposta> content, long totalElements, int page, int size
    ) {}

    public record MovimentoResposta(
            @IdentificadorJson Long id,
            MovimentoEstoqueModel.Tipo tipo,
            String quantidade,
            @IdentificadorJson Long idUnidadeMedida,
            @IdentificadorJson Long idUsuario,
            String referenciaOrigem,
            @IdentificadorJson Long idMovimentoOriginal,
            String motivoEstorno,
            LocalDateTime registradoEm,
            boolean entradaEstornada
    ) {
        private MovimentoResposta(MovimentoHistorico historico) {
            this(historico.movimento(), historico.entradaEstornada());
        }

        private MovimentoResposta(MovimentoEstoqueModel movimento, boolean entradaEstornada) {
            this(movimento.getId(), movimento.getTipo(), movimento.getQuantidade().toPlainString(),
                    movimento.getIdUnidadeMedida(), movimento.getIdUsuario(), movimento.getReferenciaOrigem(),
                    movimento.getIdMovimentoOriginal(), movimento.getMotivoEstorno(), movimento.getRegistradoEm(), entradaEstornada);
        }
    }

    public record SaldoResposta(@IdentificadorJson long idEstabelecimento, @IdentificadorJson long idProduto, @IdentificadorJson Long idUnidadeMedida,
            String codigoUnidadeMedida, String saldoFisico) {}
}
