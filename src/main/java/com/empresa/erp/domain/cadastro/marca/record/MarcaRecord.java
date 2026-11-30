package com.empresa.erp.domain.cadastro.marca.record;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Dados de entrada para o cadastro de uma Marca.
 *
 * @param nome - Nome da Marca, obrigatório e limitado a 100 caracteres após normalização.
 */
public record MarcaRecord(
		
        @NotBlank(message = "O nome da marca e obrigatorio.")
        @Size(max = 100, message = "O nome da marca deve ter ate 100 caracteres.")
        String nome
        
) {

    /**
     * Normaliza o nome removendo espaços das extremidades.
     *
     * <p>Preserva espaços internos e grafia. Valores nulos são mantidos para validação de obrigatoriedade.</p>
     */
    public MarcaRecord {
        nome = nome == null ? null : nome.trim();
    }
    
}
