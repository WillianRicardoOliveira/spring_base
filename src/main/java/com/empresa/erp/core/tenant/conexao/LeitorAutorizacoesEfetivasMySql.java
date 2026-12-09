package com.empresa.erp.core.tenant.conexao;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Optional;

import javax.sql.DataSource;

import com.empresa.erp.domain.plataforma.tenant.service.AutorizacoesEfetivasRecuperacao.Abrangencia;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacoesEfetivasRecuperacao.Concessao;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacoesEfetivasRecuperacao.Escopo;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacoesEfetivasRecuperacao.Leitura;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacoesEfetivasRecuperacao.Superficie;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacoesEfetivasRecuperacao.Tipo;

/** Leitura independente com a conexão segregada e previamente vinculada ao candidato. */
final class LeitorAutorizacoesEfetivasMySql {
    private static final int MAXIMO_CONCESSOES = 50_000;

    private LeitorAutorizacoesEfetivasMySql() {
    }

    static Optional<Leitura> ler(DataSource fonte, Escopo escopo, long expira) {
        var concessoes = new ArrayList<Concessao>();
        try (var conexao = fonte.getConnection(); var consulta = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            consulta.setMaxRows(MAXIMO_CONCESSOES + 1);
            try (var linhas = consulta.executeQuery("""
                    WITH membros AS (
                        SELECT uo.id AS membro, u.id AS usuario, o.id AS organizacao
                        FROM usuario_organizacao uo JOIN usuario u ON u.id = uo.id_usuario AND u.status = 0
                        JOIN organizacao o ON o.id = uo.id_organizacao AND o.status = 0
                        WHERE uo.status = 0
                    ), concessao AS (
                        SELECT m.membro, m.usuario, m.organizacao, p.id AS perfil, a.id AS permissao, a.chave,
                               up.tipo_abrangencia AS tipo, up.id_alvo_abrangencia AS alvo
                        FROM membros m JOIN usuario_perfil up ON up.id_usuario_organizacao = m.membro AND up.status = 0
                        JOIN perfil p ON p.id = up.id_perfil AND p.id_organizacao = m.organizacao AND p.status = 0
                        JOIN perfil_permissao pp ON pp.id_perfil = p.id AND pp.status = 0
                        JOIN permissao a ON a.id = pp.id_permissao AND a.status = 0 AND a.escopo = 'ORGANIZACAO'
                    ), empresas AS (
                        SELECT m.membro, e.id AS empresa, ue.id AS vinculo_empresa, ue.todos_estabelecimentos
                        FROM membros m JOIN usuario_empresa ue ON ue.id_usuario_organizacao = m.membro AND ue.status = 0
                        JOIN empresa e ON e.id = ue.id_empresa AND e.id_organizacao = m.organizacao AND e.status = 0
                    ), recursos AS (
                        SELECT m.membro, CAST('ORGANIZACAO' AS CHAR(15)) AS tipo, m.organizacao AS alvo, NULL AS empresa
                        FROM membros m
                        UNION ALL
                        SELECT e.membro, 'EMPRESA', e.empresa, e.empresa FROM empresas e
                        UNION ALL
                        SELECT e.membro, 'ESTABELECIMENTO', s.id, e.empresa
                        FROM empresas e JOIN estabelecimento s ON s.id_empresa = e.empresa AND s.status = 0
                        WHERE e.todos_estabelecimentos = TRUE OR EXISTS (
                            SELECT 1 FROM usuario_estabelecimento v
                            WHERE v.id_usuario_empresa = e.vinculo_empresa AND v.id_estabelecimento = s.id AND v.status = 0
                        )
                    )
                    SELECT c.usuario, c.organizacao, c.perfil, c.permissao, c.chave,
                           'ORGANIZACAO', c.tipo, c.alvo, c.tipo, c.alvo
                    FROM concessao c WHERE c.tipo = 'ORGANIZACAO' AND c.alvo = c.organizacao
                    UNION DISTINCT
                    SELECT c.usuario, c.organizacao, c.perfil, c.permissao, c.chave,
                           'RECURSO', c.tipo, c.alvo, r.tipo, r.alvo
                    FROM concessao c JOIN recursos r ON r.membro = c.membro
                    WHERE EXISTS (
                        SELECT 1 FROM permissao_abrangencia pa
                        WHERE pa.id_permissao = c.permissao AND pa.tipo_abrangencia = c.tipo
                    ) AND ((c.tipo = 'ORGANIZACAO' AND c.alvo = c.organizacao)
                        OR (c.tipo = 'EMPRESA' AND c.alvo = r.empresa)
                        OR (c.tipo = 'ESTABELECIMENTO' AND r.tipo = c.tipo AND c.alvo = r.alvo))
                    """)) {
                while (linhas.next()) {
                    if (concessoes.size() == MAXIMO_CONCESSOES || expira - System.nanoTime() <= 0) {
                        return Optional.empty();
                    }
                    concessoes.add(new Concessao(linhas.getLong(1), linhas.getLong(2), linhas.getLong(3),
                            linhas.getLong(4), linhas.getString(5), Superficie.valueOf(linhas.getString(6)),
                            new Abrangencia(Tipo.valueOf(linhas.getString(7)), linhas.getLong(8)),
                            new Abrangencia(Tipo.valueOf(linhas.getString(9)), linhas.getLong(10))));
                }
                return expira - System.nanoTime() > 0
                        ? Optional.of(new Leitura(escopo, true, EnumSet.allOf(Superficie.class), concessoes))
                        : Optional.empty();
            }
        } catch (SQLException | RuntimeException falha) {
            return Optional.empty();
        }
    }
}
