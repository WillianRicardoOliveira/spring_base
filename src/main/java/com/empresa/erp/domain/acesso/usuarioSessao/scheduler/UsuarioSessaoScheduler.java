package com.empresa.erp.domain.acesso.usuarioSessao.scheduler;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.empresa.erp.domain.acesso.usuarioLoginTentativa.service.UsuarioLoginTentativaService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class UsuarioSessaoScheduler {

    private static final Logger LOGGER = LoggerFactory.getLogger(UsuarioSessaoScheduler.class);
    private static final int TENANTS_POR_EXECUCAO = 32;

    private final UsuarioSessaoService usuarioSessaoService;

    @Autowired
    private UsuarioLoginTentativaService usuarioLoginTentativaService;

    @Autowired
    private LocalizacaoBancoTenantPlataformaRepository catalogo;

    private long ultimoTenantProcessado;

    @Scheduled(cron = "${api.security.refresh-token.cleanup-cron}")
    public synchronized void revogarSessoesExpiradas() {
        executarManutencao("sessoes-plataforma", usuarioSessaoService::revogarSessoesExpiradasPlataforma);
        executarManutencao("reservas-plataforma", () -> usuarioLoginTentativaService.limparReservasVencidasPlataforma());
        executarManutencaoDosTenants();
    }

    private void executarManutencaoDosTenants() {
        List<Long> tenants;
        try {
            // A transação de leitura do catálogo termina ao retornar o lote.
            tenants = catalogo.buscarIdsElegiveisParaManutencao(
                    ultimoTenantProcessado, Limit.of(TENANTS_POR_EXECUCAO));
        } catch (RuntimeException falha) {
            LOGGER.warn("Falha na consulta do catalogo para manutencao (tipo={}).",
                    falha.getClass().getSimpleName());
            return;
        }

        for (Long idTenant : tenants) {
            executarManutencao("sessoes-tenant", () -> usuarioSessaoService.revogarSessoesExpiradasTenant(idTenant));
            executarManutencao("reservas-tenant", () -> usuarioLoginTentativaService.limparReservasVencidasTenant(idTenant));
            // Uma operação com falha só é reconsiderada na próxima passagem.
            ultimoTenantProcessado = idTenant;
        }
        if (tenants.size() < TENANTS_POR_EXECUCAO) {
            ultimoTenantProcessado = 0;
        }
    }

    private static void executarManutencao(String etapa, Runnable operacao) {
        try {
            operacao.run();
        } catch (RuntimeException falha) {
            LOGGER.warn("Falha na manutencao agendada (etapa={}, tipo={}).",
                    etapa, falha.getClass().getSimpleName());
        }
    }
}
