package com.empresa.erp.domain.plataforma.tenant.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.core.tenant.estado.EstadoCicloVidaTenant;
import com.empresa.erp.domain.plataforma.tenant.controller.ConsultaTenantPlataformaController.TenantResumo;
import com.empresa.erp.domain.plataforma.tenant.model.TenantModel;
import com.empresa.erp.domain.plataforma.tenant.repository.TenantPlataformaRepository;

class ConsultaTenantPlataformaControllerTest {

    private final ContextoTenant tenant = new ContextoTenant();
    private final ContextoOrigemPersistencia origem = new ContextoOrigemPersistencia(tenant);
    private final TenantPlataformaRepository repository = mock(TenantPlataformaRepository.class);
    private final ConsultaTenantPlataformaController controller =
            new ConsultaTenantPlataformaController(origem, repository);

    @Test
    void exigeAutoridadeDeListagem() throws NoSuchMethodException {
        var autorizacao = ConsultaTenantPlataformaController.class
                .getMethod("listar", String.class, Pageable.class)
                .getAnnotation(PreAuthorize.class);

        assertThat(autorizacao).isNotNull();
        assertThat(autorizacao.value()).isEqualTo("hasAuthority('PLATAFORMA_TENANT_LISTAR')");
    }

    @Test
    void rejeitaOrigemEmpresarialAntesDaConsulta() {
        tenant.definir(9L);
        origem.definirTenant();

        assertThatThrownBy(() -> controller.listar("", PageRequest.of(0, 10)))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void listaResumoDoCatalogoNaOrigemPlataforma() {
        origem.definirPlataforma();
        var paginacao = PageRequest.of(1, 10);
        var cliente = mock(TenantModel.class);
        when(cliente.getId()).thenReturn(7L);
        when(cliente.getSubdominio()).thenReturn("cliente-a");
        when(cliente.getEstadoCicloVida()).thenReturn(EstadoCicloVidaTenant.EM_PROVISIONAMENTO);
        when(repository.findBySubdominioContainingIgnoreCase("cliente", paginacao))
                .thenReturn(new PageImpl<>(List.of(cliente), paginacao, 21));

        var resultado = controller.listar(" cliente ", paginacao);

        assertThat(resultado.getTotalElements()).isEqualTo(21);
        assertThat(resultado.getContent()).containsExactly(
                new TenantResumo(7L, "cliente-a", EstadoCicloVidaTenant.EM_PROVISIONAMENTO, false));
    }
}
