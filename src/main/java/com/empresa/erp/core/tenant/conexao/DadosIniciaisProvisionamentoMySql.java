package com.empresa.erp.core.tenant.conexao;

import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

import javax.sql.DataSource;

/** Verifica os dados oficiais inseridos pela baseline empresarial, sem reaplicá-la. */
final class DadosIniciaisProvisionamentoMySql {

    private static final Set<String> PAISES_DOCUMENTOS = Set.of("BR:CNPJ", "PY:RUC");
    private static final Set<String> PERMISSOES = Set.of(
            "ACESSO_PERFIL_CRIAR",
            "ACESSO_PERFIL_LISTAR",
            "ACESSO_PERFIL_DETALHAR",
            "ACESSO_PERFIL_EDITAR",
            "ACESSO_PERFIL_EXCLUIR",
            "ACESSO_PERMISSAO_LISTAR",
            "ACESSO_PERMISSAO_DETALHAR",
            "ACESSO_PERFIL_PERMISSAO_CRIAR",
            "ACESSO_PERFIL_PERMISSAO_LISTAR",
            "ACESSO_PERFIL_PERMISSAO_DETALHAR",
            "ACESSO_PERFIL_PERMISSAO_EXCLUIR",
            "ACESSO_USUARIO_PERFIL_CRIAR",
            "ACESSO_USUARIO_PERFIL_LISTAR",
            "ACESSO_USUARIO_PERFIL_DETALHAR",
            "ACESSO_USUARIO_PERFIL_EXCLUIR",
            "ACESSO_USUARIO_CRIAR",
            "ACESSO_USUARIO_LISTAR",
            "ACESSO_USUARIO_DETALHAR",
            "ACESSO_USUARIO_EXCLUIR",
            "ACESSO_USUARIO_EMPRESA_CRIAR",
            "ACESSO_USUARIO_EMPRESA_LISTAR",
            "ACESSO_USUARIO_EMPRESA_DETALHAR",
            "ACESSO_USUARIO_EMPRESA_EDITAR",
            "ACESSO_USUARIO_EMPRESA_EXCLUIR",
            "ACESSO_USUARIO_ESTABELECIMENTO_CRIAR",
            "ACESSO_USUARIO_ESTABELECIMENTO_LISTAR",
            "ACESSO_USUARIO_ESTABELECIMENTO_DETALHAR",
            "ACESSO_USUARIO_ESTABELECIMENTO_EXCLUIR",
            "CADASTRO_PRODUTO_CRIAR",
            "CADASTRO_PRODUTO_LISTAR",
            "CADASTRO_PRODUTO_DETALHAR",
            "CADASTRO_PRODUTO_EDITAR",
            "CADASTRO_PRODUTO_EXCLUIR",
            "CADASTRO_MARCA_CRIAR",
            "CADASTRO_MARCA_LISTAR",
            "CADASTRO_MARCA_DETALHAR",
            "CADASTRO_MARCA_EDITAR",
            "CADASTRO_MARCA_EXCLUIR");

    private DadosIniciaisProvisionamentoMySql() {
    }

    /** Confere os identificadores do recibo e o perfil de sistema com abrangência organizacional. */
    static boolean conferirPerfilInicial(DataSource fonte, long organizacaoId, long usuarioId,
            String nome, String email, long expira) throws SQLException {
        try (var conexao = fonte.getConnection(); var consulta = conexao.prepareStatement("""
                SELECT organizacao.id, usuario.id, perfil.id, permissao.chave,
                       permissao.sistema = TRUE AND permissao.status = 0
                         AND CAST(permissao.escopo AS BINARY) = 'ORGANIZACAO'
                FROM usuario
                JOIN usuario_organizacao membro ON membro.id_usuario = usuario.id AND membro.status = 0
                JOIN organizacao ON organizacao.id = membro.id_organizacao AND organizacao.status = 0
                JOIN usuario_perfil vinculo ON vinculo.id_usuario_organizacao = membro.id AND vinculo.status = 0
                JOIN perfil ON perfil.id = vinculo.id_perfil AND perfil.id_organizacao = organizacao.id
                  AND perfil.status = 0 AND CAST(perfil.tipo_sistema AS BINARY) = 'ADMINISTRADOR'
                JOIN perfil_permissao acesso ON acesso.id_perfil = perfil.id AND acesso.status = 0
                JOIN permissao ON permissao.id = acesso.id_permissao
                WHERE usuario.status = 0 AND usuario.id = ? AND organizacao.id = ?
                  AND OCTET_LENGTH(usuario.senha) = 60 AND LEFT(usuario.senha, 3) IN ('$2a', '$2b', '$2y')
                  AND CAST(usuario.email AS BINARY) = CAST(? AS BINARY)
                  AND CAST(organizacao.nome AS BINARY) = CAST(? AS BINARY)
                  AND CAST(vinculo.tipo_abrangencia AS BINARY) = 'ORGANIZACAO'
                  AND vinculo.id_alvo_abrangencia = organizacao.id
                  AND NOT EXISTS (
                      SELECT 1 FROM usuario_perfil outro
                      WHERE outro.id_usuario_organizacao = membro.id AND outro.status = 0 AND outro.id <> vinculo.id)
                """)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            consulta.setMaxRows(PERMISSOES.size() + 1);
            consulta.setLong(1, usuarioId);
            consulta.setLong(2, organizacaoId);
            consulta.setString(3, email);
            consulta.setString(4, nome);
            try (var linhas = consulta.executeQuery()) {
                long organizacao = 0;
                long usuario = 0;
                long perfil = 0;
                Set<String> efetivas = new HashSet<>();
                while (linhas.next()) {
                    if (organizacao == 0) {
                        organizacao = linhas.getLong(1);
                        usuario = linhas.getLong(2);
                        perfil = linhas.getLong(3);
                    }
                    if (organizacao != linhas.getLong(1) || usuario != linhas.getLong(2) || perfil != linhas.getLong(3)
                            || !linhas.getBoolean(5) || !efetivas.add(linhas.getString(4))) {
                        return false;
                    }
                }
                return efetivas.equals(PERMISSOES);
            }
        }
    }

    static boolean conferir(DataSource fonte, long expira) throws SQLException {
        try (var conexao = fonte.getConnection(); var consulta = conexao.createStatement()) {
            consulta.setMaxRows(PERMISSOES.size() + 1);
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            try (var linhas = consulta.executeQuery("""
                    SELECT pais.codigo, tipo.codigo
                    FROM pais_tipo_documento_fiscal vinculo
                    JOIN pais ON pais.codigo = vinculo.pais
                    JOIN tipo_documento_fiscal tipo ON tipo.codigo = vinculo.tipo_documento_fiscal
                    WHERE vinculo.status = 0 AND pais.status = 0 AND tipo.status = 0
                      AND ((BINARY pais.codigo = 'BR' AND BINARY tipo.codigo = 'CNPJ')
                        OR (BINARY pais.codigo = 'PY' AND BINARY tipo.codigo = 'RUC'))
                    """)) {
                Set<String> efetivos = new HashSet<>();
                while (linhas.next()) {
                    if (!efetivos.add(linhas.getString(1) + ":" + linhas.getString(2))) {
                        return false;
                    }
                }
                if (!efetivos.equals(PAISES_DOCUMENTOS)) {
                    return false;
                }
            }
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            try (var linhas = consulta.executeQuery("""
                    SELECT permissao.chave
                    FROM permissao
                    JOIN permissao_abrangencia abrangencia ON abrangencia.id_permissao = permissao.id
                    WHERE permissao.status = 0 AND permissao.sistema = TRUE
                      AND BINARY permissao.escopo = 'ORGANIZACAO'
                      AND BINARY abrangencia.tipo_abrangencia = 'ORGANIZACAO'
                    """)) {
                Set<String> efetivas = new HashSet<>();
                while (linhas.next()) {
                    if (!efetivas.add(linhas.getString(1))) {
                        return false;
                    }
                }
                return efetivas.equals(PERMISSOES);
            }
        }
    }
}
