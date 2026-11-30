package com.empresa.erp.domain.cadastro.marca.record;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AtualizaMarcaRecordTest {

    @Test
    void normalizaNomePreservandoIdentificadorEspacosInternosEGrafia() {
        var dados = new AtualizaMarcaRecord(3L, "  Café  Nacional  ");

        assertThat(dados.id()).isEqualTo(3L);
        assertThat(dados.nome()).isEqualTo("Café  Nacional");
    }

    @Test
    void preservaNomeNuloParaValidacaoDeObrigatoriedade() {
        var dados = new AtualizaMarcaRecord(3L, null);

        assertThat(dados.nome()).isNull();
    }
}
