package com.empresa.erp.domain.cadastro.produto.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoSequenciaModel;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoSequenciaRepository;

class ProdutoSequenciaServiceTest {
    @Test
    void inicializaEBloqueiaAntesDeIncrementar() throws Exception {
        var repository = mock(ProdutoSequenciaRepository.class);
        var construtor = ProdutoSequenciaModel.class.getDeclaredConstructor();
        construtor.setAccessible(true);
        var sequencia = construtor.newInstance();
        ReflectionTestUtils.setField(sequencia, "ultimoCodigo", 0L);
        when(repository.buscarParaAtualizacao(7L)).thenReturn(Optional.of(sequencia));
        assertThat(new ProdutoSequenciaService(repository).gerar(7L)).isEqualTo(1L);
        var ordem = inOrder(repository);
        ordem.verify(repository).inicializar(7L);
        ordem.verify(repository).buscarParaAtualizacao(7L);
    }

    @Test
    void impedeOverflowSemReiniciarCodigo() throws Exception {
        var construtor = ProdutoSequenciaModel.class.getDeclaredConstructor();
        construtor.setAccessible(true);
        var sequencia = construtor.newInstance();
        ReflectionTestUtils.setField(sequencia, "ultimoCodigo", Long.MAX_VALUE);
        assertThatThrownBy(sequencia::proximoCodigo).isInstanceOf(ValidacaoException.class);
        assertThat(sequencia.getUltimoCodigo()).isEqualTo(Long.MAX_VALUE);
    }
}
