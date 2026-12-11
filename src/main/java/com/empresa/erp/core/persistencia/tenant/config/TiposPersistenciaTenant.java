package com.empresa.erp.core.persistencia.tenant.config;

import java.util.List;

import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;

import com.empresa.erp.domain.acesso.abrangencia.model.PermissaoAbrangenciaModel;
import com.empresa.erp.domain.acesso.perfil.model.PerfilModel;
import com.empresa.erp.domain.acesso.perfilPermissao.model.PerfilPermissaoModel;
import com.empresa.erp.domain.acesso.permissao.model.PermissaoModel;
import com.empresa.erp.domain.acesso.usuarioEmpresa.model.UsuarioEmpresaModel;
import com.empresa.erp.domain.acesso.usuarioEstabelecimento.model.UsuarioEstabelecimentoModel;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.model.UsuarioLoginTentativaModel;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.model.UsuarioOrganizacaoModel;
import com.empresa.erp.domain.acesso.usuarioPerfil.model.UsuarioPerfilModel;
import com.empresa.erp.domain.acesso.usuarioSessao.model.UsuarioSessaoModel;
import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.base.model.CadastroModel;
import com.empresa.erp.domain.cadastro.marca.model.MarcaModel;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoSequenciaModel;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.pais.model.PaisModel;
import com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.model.PaisTipoDocumentoFiscalId;
import com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.model.PaisTipoDocumentoFiscalModel;
import com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.model.TipoDocumentoFiscalModel;
import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.plataforma.organizacao.convite.model.ConviteOrganizacaoModel;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

/**
 * Centraliza os tipos JPA explicitamente gerenciados pela persistência
 * empresarial e reutilizados pela sua validação estrutural.
 */
final class TiposPersistenciaTenant {

    /**
     * Impede a instanciação desta classe utilitária.
     */
    private TiposPersistenciaTenant() {
    }

    /**
     * Cria a definição explícita dos tipos gerenciados pelo Hibernate
     * para os bancos empresariais.
     *
     * @return os tipos JPA empresariais, sem varredura de pacotes
     */
    static final String MAPEAMENTO_REVISOES_ACESSO = "META-INF/revisoes-acesso-tenant.xml";

    static PersistenceManagedTypes obter() {
        return PersistenceManagedTypes.of(
                List.of(
                        AuditoriaModel.class.getName(),
                        CadastroModel.class.getName(),
                        ConviteOrganizacaoModel.class.getName(),
                        EmpresaModel.class.getName(),
                        EstabelecimentoModel.class.getName(),
                        MarcaModel.class.getName(),
                        MovimentoEstoqueModel.class.getName(),
                        OrganizacaoModel.class.getName(),
                        PaisModel.class.getName(),
                        PaisTipoDocumentoFiscalId.class.getName(),
                        PaisTipoDocumentoFiscalModel.class.getName(),
                        PerfilModel.class.getName(),
                        PerfilPermissaoModel.class.getName(),
                        PermissaoAbrangenciaModel.class.getName(),
                        PermissaoModel.class.getName(),
                        ProdutoModel.class.getName(),
                        ProdutoSequenciaModel.class.getName(),
                        TipoDocumentoFiscalModel.class.getName(),
                        UnidadeMedidaModel.class.getName(),
                        UsuarioEmpresaModel.class.getName(),
                        UsuarioEstabelecimentoModel.class.getName(),
                        UsuarioLoginTentativaModel.class.getName(),
                        UsuarioModel.class.getName(),
                        UsuarioOrganizacaoModel.class.getName(),
                        UsuarioPerfilModel.class.getName(),
                        UsuarioIdentidadeExternaModel.class.getName(),
                        UsuarioSessaoModel.class.getName()),
                List.of());
    }
}
