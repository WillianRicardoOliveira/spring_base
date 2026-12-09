package com.empresa.erp.domain.usuario.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;

import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;

class RevogacaoVinculoOrganizacionalServiceTest {
    private final UsuarioService usuarios = mock(UsuarioService.class);
    private final DiarioRevogacaoTenant diario = mock(DiarioRevogacaoTenant.class);
    private final RevogacaoVinculoOrganizacionalService.Assinador assinador =
            mock(RevogacaoVinculoOrganizacionalService.Assinador.class);
    private final RevogacaoVinculoOrganizacionalService.LeituraAutorizada leitor =
            mock(RevogacaoVinculoOrganizacionalService.LeituraAutorizada.class);
    private final DiarioRevogacaoTenant.Evento evento = new DiarioRevogacaoTenant.Evento(1, UUID.randomUUID(),
            DiarioRevogacaoTenant.Tipo.VINCULO_ORGANIZACIONAL, 2, 3L, 4L, DiarioRevogacaoTenant.Origem.EMPRESARIAL,
            null, 5L, null, 6, "a".repeat(64));

    @Test
    void comprovanteHistoricoConfirmaSemReexecutarRevogacao() throws Exception {
        var servico = servico();
        String dados = "dpt-vinculo-recibo-v1:" + evento.id() + ":" + evento.digest() + ":7";
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(dados.getBytes(StandardCharsets.US_ASCII)));
        byte[] prova = {1};
        when(leitor.ler(evento)).thenReturn(Optional.of(digest));
        when(assinador.recibo(evento, digest)).thenReturn(prova);
        when(diario.reconciliar(evento, digest, prova)).thenReturn(true);

        assertTrue(servico.recuperar(evento.tenant(), evento.id()));
        verifyNoInteractions(usuarios);
        verify(diario, never()).registrar(any(), any());
    }

    @Test
    void comprovanteIncompativelMantemIntencaoIndeterminada() {
        var servico = servico();
        when(leitor.ler(evento)).thenReturn(Optional.of("0".repeat(64)));

        assertFalse(servico.recuperar(evento.tenant(), evento.id()));
        verify(diario).marcarRevogacaoIndeterminada(evento);
        verify(diario, never()).reconciliar(any(), any(), any());
        verifyNoInteractions(usuarios, assinador);
    }

    private RevogacaoVinculoOrganizacionalService servico() {
        @SuppressWarnings("unchecked")
        ObjectProvider<RevogacaoVinculoOrganizacionalService.LeituraAutorizada> leitores = mock(ObjectProvider.class);
        when(leitores.getIfAvailable()).thenReturn(leitor);
        when(diario.consultarRevogacaoVinculo(evento.tenant(), evento.id())).thenReturn(Optional.of(evento));
        return new RevogacaoVinculoOrganizacionalService(usuarios, mock(OrganizacaoRepository.class),
                mock(ContextoOrganizacao.class), mock(ContextoOrigemPersistencia.class), mock(ContextoTenant.class),
                diario, assinador, leitores, mock(PlatformTransactionManager.class));
    }
}
