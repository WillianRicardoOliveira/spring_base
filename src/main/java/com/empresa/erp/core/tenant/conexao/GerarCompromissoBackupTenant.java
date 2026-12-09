package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

import javax.sql.DataSource;

/** Exporta e calcula o compromisso na mesma sessão, dentro de um snapshot iniciado aqui. */
public final class GerarCompromissoBackupTenant {
    public Resultado gerar(DataSource origem, String banco, CompromissoConteudoMySql.Perfil perfil,
            Exportacao exportacao, long prazo) throws SQLException, IOException {
        Objects.requireNonNull(exportacao);
        CompromissoConteudoMySql.exigirPrazo(prazo);
        try (var conexao = origem.getConnection()) {
            CompromissoConteudoMySql.iniciarSnapshot(conexao, prazo);
            try {
                String conteudo = new CompromissoConteudoMySql().calcular(conexao, banco, perfil, prazo);
                Artefato exportado = exportacao.exportar(conexao, prazo);
                CompromissoConteudoMySql.exigirPrazo(prazo);
                return new Resultado(exportado, perfil.id(), conteudo);
            } finally {
                conexao.rollback();
            }
        }
    }

    public PreflightBackupTenant.Manifesto gerarNativo(ExportarBackupMySqlShellTenant exportador,
            PreflightBackupTenant.Identidade origem, String versaoFlyway, java.util.Set<String> tabelas,
            long limiteBytes, long prazo) throws IOException {
        var resultado = exportador.exportar(origem, tabelas, limiteBytes, prazo);
        var artefato = resultado.artefato();
        return new PreflightBackupTenant.Manifesto("dpt-backup-tenant-v1", resultado.origem(), versaoFlyway,
                true, artefato.tamanho(), artefato.sha256(), resultado.checksumsSha256(), artefato.versao(),
                ExportarBackupMySqlShellTenant.PERFIL);
    }

    @FunctionalInterface
    public interface Exportacao {
        /** Consome esta própria sessão de leitura e devolve a versão imutável produzida. */
        Artefato exportar(Connection snapshot, long prazo) throws SQLException, IOException;
    }

    public record Artefato(String versao, String sha256, long tamanho) {
        public Artefato {
            if (versao == null || versao.isBlank() || sha256 == null || !sha256.matches("[0-9a-f]{64}") || tamanho <= 0) {
                throw new IllegalArgumentException("Artefato exportado invalido.");
            }
        }
    }

    public record Resultado(Artefato artefato, String perfil, String conteudoSha256) {
        public Resultado {
            Objects.requireNonNull(artefato);
        }
    }
}
