package com.empresa.erp.domain.cadastro.marca.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Dados de entrada para a atualização de uma Marca.
 *
 * @param id - Identificador da Marca.
 * @param nome - Nome da Marca, obrigatório e limitado a 100 caracteres após normalização.
 */
public record AtualizaMarcaRecord(
		
        @NotNull @IdentificadorJson Long id,
        @NotBlank(message = "O nome da marca e obrigatorio.")
        @Size(max = 100, message = "O nome da marca deve ter ate 100 caracteres.")
        String nome
        
) {

    /**
     * Normaliza o nome removendo espaços das extremidades.
     *
     * <p>Preserva espaços internos e grafia. Valores nulos são mantidos para validação de obrigatoriedade.</p>
     */
    public AtualizaMarcaRecord {
        nome = nome == null ? null : nome.trim();
    }
    
}
