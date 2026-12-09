package com.empresa.erp.domain.acesso.usuarioSessao.scheduler;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;

import com.empresa.erp.domain.acesso.usuarioLoginTentativa.service.UsuarioLoginTentativaService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;

@ExtendWith(MockitoExtension.class)
class UsuarioSessaoSchedulerTest {

    @Mock
    private UsuarioSessaoService sessoes;
    @Mock
    private UsuarioLoginTentativaService reservas;
    @Mock
    private LocalizacaoBancoTenantPlataformaRepository catalogo;
    @InjectMocks
    private UsuarioSessaoScheduler scheduler;

    @Test
    void executaManutencaoCentralEContinuaAposFalhaIndividual() {
        when(catalogo.buscarIdsElegiveisParaManutencao(0L, Limit.of(32))).thenReturn(List.of(7L, 8L));
        doThrow(new IllegalStateException()).when(sessoes).revogarSessoesExpiradasTenant(7L);

        scheduler.revogarSessoesExpiradas();

        verify(sessoes).revogarSessoesExpiradasPlataforma();
        verify(reservas).limparReservasVencidasPlataforma();
        verify(sessoes).revogarSessoesExpiradasTenant(7L);
        verify(reservas).limparReservasVencidasTenant(7L);
        verify(sessoes).revogarSessoesExpiradasTenant(8L);
        verify(reservas).limparReservasVencidasTenant(8L);
    }
}
