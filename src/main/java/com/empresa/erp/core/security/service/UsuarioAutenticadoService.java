package com.empresa.erp.core.security.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.plataforma.usuario.repository.UsuarioPlataformaRepository;
import com.empresa.erp.domain.usuario.repository.UsuarioRepository;

@Service
public class UsuarioAutenticadoService {

    private final ContextoOrigemPersistencia contextoOrigem;
    private final UsuarioPlataformaRepository usuariosPlataforma;
    private final UsuarioRepository usuariosTenant;
    private final TransactionTemplate leituraPlataforma;
    private final TransactionTemplate leituraTenant;

    public UsuarioAutenticadoService(
            ContextoOrigemPersistencia contextoOrigem,
            UsuarioPlataformaRepository usuariosPlataforma,
            UsuarioRepository usuariosTenant,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager plataforma,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager tenant
    ) {
        this.contextoOrigem = contextoOrigem;
        this.usuariosPlataforma = usuariosPlataforma;
        this.usuariosTenant = usuariosTenant;
        this.leituraPlataforma = new TransactionTemplate(plataforma);
        this.leituraTenant = new TransactionTemplate(tenant);
        this.leituraPlataforma.setReadOnly(true);
        this.leituraTenant.setReadOnly(true);
    }

    public UsuarioAutenticado buscarPorEmail(String email) {
        var usuario = switch (contextoOrigem.getOrigem()) {
            case PLATAFORMA -> leituraPlataforma.execute(
                    transacao -> usuariosPlataforma.findByEmailIgnoreCase(email).orElse(null)
            );
            case TENANT -> leituraTenant.execute(
                    transacao -> usuariosTenant.findByEmailIgnoreCase(email)
            );
        };

        return usuario != null && usuario.isEnabled()
                ? new UsuarioAutenticado(usuario, List.of())
                : null;
    }
}
