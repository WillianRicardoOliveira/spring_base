package com.empresa.erp.domain.cadastro.marca.record;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MarcaRecordTest {

    @Test
    void normalizaNomePreservandoEspacosInternosEGrafia() {
        var dados = new MarcaRecord("  Café  Nacional  ");

        assertThat(dados.nome()).isEqualTo("Café  Nacional");
    }

    @Test
    void preservaNomeNuloParaValidacaoDeObrigatoriedade() {
        var dados = new MarcaRecord(null);

        assertThat(dados.nome()).isNull();
    }
}
