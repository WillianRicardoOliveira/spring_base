package com.empresa.erp.domain.acesso.perfil.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

class IntencaoRevogacaoPerfilTest {

    @Test
    void rejeitaIntencaoAnteriorAReativacaoDaPermissao() {
        var autenticacao = operador("ACESSO_PERFIL_PERMISSAO_EXCLUIR");
        var antiga = new IntencaoRevogacaoPerfil(Tipo.PERFIL_PERMISSAO, 1, 2, 3, 4L, 1, StatusEnum.ATIVO);
        var atual = new IntencaoRevogacaoPerfil(Tipo.PERFIL_PERMISSAO, 1, 2, 3, 4L, 3, StatusEnum.ATIVO);
        var evento = antiga.autorizar(Origem.TENANT, 1, 2, autenticacao);

        assertFalse(atual.permiteAlteracao(evento, Origem.TENANT, 1, 2, autenticacao));
        assertTrue(antiga.permiteAlteracao(evento, Origem.TENANT, 1, 2, autenticacao));
    }

    @Test
    void novaAtribuicaoNaoAproveitaAIntencaoDoVinculoRemovido() {
        var autenticacao = operador("ACESSO_USUARIO_PERFIL_EXCLUIR");
        var anterior = new IntencaoRevogacaoPerfil(Tipo.USUARIO_PERFIL, 1, 2, 3, 4L, 1, StatusEnum.ATIVO);
        var nova = new IntencaoRevogacaoPerfil(Tipo.USUARIO_PERFIL, 1, 2, 5, 4L, 1, StatusEnum.ATIVO);
        var evento = anterior.autorizar(Origem.TENANT, 1, 2, autenticacao);
        var eventoNovo = nova.autorizar(Origem.TENANT, 1, 2, autenticacao);

        assertNotEquals(evento.id(), eventoNovo.id());
        assertNotEquals(IntencaoRevogacaoPerfil.reciboExecutado(evento),
                IntencaoRevogacaoPerfil.reciboExecutado(eventoNovo));
        assertFalse(nova.permiteAlteracao(evento, Origem.TENANT, 1, 2, autenticacao));
        assertEquals(eventoNovo, nova.autorizar(Origem.TENANT, 1, 2, autenticacao));
    }

    @Test
    void exigeAutoridadeEspecificaEOrganizacaoVigente() {
        var perfil = new IntencaoRevogacaoPerfil(Tipo.PERFIL, 1, 2, 3, null, 1, StatusEnum.ATIVO);
        assertThrows(AccessDeniedException.class,
                () -> perfil.autorizar(Origem.TENANT, 1, 2, operador("ACESSO_USUARIO_PERFIL_EXCLUIR")));
        assertThrows(AccessDeniedException.class,
                () -> perfil.autorizar(Origem.TENANT, 1, 9, operador("ACESSO_PERFIL_EXCLUIR")));
    }

    @Test
    void digestNovoVinculaARevisaoEfetivamenteObservadaDoPai() {
        var alvo = new IntencaoRevogacaoPerfil(Tipo.USUARIO_PERFIL, 1, 2, 3, 4L, 6, StatusEnum.ATIVO);
        var evento = alvo.autorizar(Origem.TENANT, 1, 2, operador("ACESSO_USUARIO_PERFIL_EXCLUIR"));
        assertNotEquals(IntencaoRevogacaoPerfil.reciboExecutadoComPerfil(evento, 31),
                IntencaoRevogacaoPerfil.reciboExecutadoComPerfil(evento, 32));
        assertNotEquals(IntencaoRevogacaoPerfil.reciboExecutado(evento),
                IntencaoRevogacaoPerfil.reciboExecutadoComPerfil(evento, 31));
        var pisos = com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant
                .pisosDePerfil(evento, 2, 31L).orElseThrow();
        assertTrue(pisos.containsValue(7L));
        assertTrue(pisos.containsValue(31L));
        assertTrue(com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant
                .pisosDePerfil(evento, 2, null).isEmpty());
        assertFalse(com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant
                .pisosDePerfilConferem(pisos, pisos, java.util.Map.of(), java.util.Map.of()));
    }

    @Test
    void negaDigestAlteradoEComprovanteHistoricoDeLinhaFilha() {
        var alvo = new IntencaoRevogacaoPerfil(Tipo.PERFIL_PERMISSAO, 1, 2, 3, 4L, 6, StatusEnum.ATIVO);
        var evento = alvo.autorizar(Origem.TENANT, 1, 2, operador("ACESSO_PERFIL_PERMISSAO_EXCLUIR"));
        String valido = IntencaoRevogacaoPerfil.reciboExecutadoComPerfil(evento, 32);
        assertTrue(IntencaoRevogacaoPerfil.comprovanteCorresponde(evento, valido, 32L));
        assertFalse(IntencaoRevogacaoPerfil.comprovanteCorresponde(evento, valido, 31L));
        assertFalse(IntencaoRevogacaoPerfil.comprovanteCorresponde(evento, valido, null));
        assertFalse(IntencaoRevogacaoPerfil.comprovanteCorresponde(
                evento, IntencaoRevogacaoPerfil.reciboExecutado(evento), 32L));
    }

    private static UsernamePasswordAuthenticationToken operador(String chave) {
        var usuario = mock(UsuarioModel.class);
        when(usuario.getId()).thenReturn(8L);
        when(usuario.getStatus()).thenReturn(StatusEnum.ATIVO);
        var permissoes = List.of(new SimpleGrantedAuthority(chave));
        return UsernamePasswordAuthenticationToken.authenticated(new UsuarioAutenticado(usuario, permissoes),
                null, permissoes);
    }
}