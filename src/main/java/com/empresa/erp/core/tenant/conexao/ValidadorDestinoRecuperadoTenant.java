package com.empresa.erp.core.tenant.conexao;

import java.sql.SQLException;

import javax.sql.DataSource;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Plano;
import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.Drenagem;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Alvo;
import com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant;
import com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant.Evidencia;
import com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant.Marco;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;

/** Validação somente leitura de uma localização candidata já preparada para recuperação. */
public final class ValidadorDestinoRecuperadoTenant {

    private final ValidadorSchemaTenant schema;

    public ValidadorDestinoRecuperadoTenant(ValidadorSchemaTenant schema) {
        this.schema = java.util.Objects.requireNonNull(schema);
    }

    /**
     * A fonte precisa estar vinculada ao destino autorizado e usar identidade restrita.
     * A compatibilidade estrutural não libera pools nem atesta a reconciliação de segurança.
     */
    /**
     * Invalida o pool local e verifica a compatibilidade apenas enquanto a contenção
     * original continuar vigente. Não confirma drenagem distribuída nem autoriza o corte.
     */
    boolean compativelSobContencao(Plano plano, long revisao, DataSource destino,
            LocalizacaoBancoTenantPlataformaRepository catalogo, GerenciadorPoolsTenant pools) {
        if (plano == null || destino == null || revisao <= 0) {
            return false;
        }
        long tenant = plano.origem().tenant();
        long localizacao = plano.origem().localizacao();
        if (catalogo.contarContencaoRecuperacao(tenant, revisao, localizacao) != 1) {
            return false;
        }
        pools.suspenderTenantLocal(tenant, revisao);
        return compativel(plano, destino) && catalogo.contarContencaoRecuperacao(tenant, revisao, localizacao) == 1;
    }

    /**
     * Gate estrutural para uso futuro pelo coordenador. A evidência precisa vir da
     * fonte autenticada da recuperação e estar vinculada à suspensão em curso.
     */
    boolean compativelAposDrenagem(Plano plano, Alvo alvo, Drenagem drenagem, DataSource destino,
            LocalizacaoBancoTenantPlataformaRepository catalogo, GerenciadorPoolsTenant pools) {
        return plano != null && alvo != null && plano.origem().tenant() == alvo.tenant()
                && plano.origem().localizacao() == alvo.localizacao()
                && ConfiguracaoEvidenciaEncerramentoTenant.drenagemConcluida(alvo, drenagem)
                && compativelSobContencao(plano, alvo.revisaoCatalogo(), destino, catalogo, pools);
    }

    /**
     * Avalia prontidão estrutural e de segurança, sem liberar o catálogo. O coordenador
     * futuro deve fornecer evidências autenticadas e revalidar os checkpoints na transição.
     */
    boolean compativelAposReconciliacao(PreflightBackupTenant.Plano plano, String sha256, Alvo alvo,
            Drenagem drenagem, Marco reservado, Marco ancorado, Evidencia seguranca, DataSource destino,
            DiarioRevogacaoTenant diario,
            LocalizacaoBancoTenantPlataformaRepository catalogo, GerenciadorPoolsTenant pools, long expira) {
        return expira - System.nanoTime() > 0 && plano != null && sha256 != null
                && sha256.matches("[0-9a-f]{64}") && alvo != null && reservado != null
                && reservado.tenant() == alvo.tenant() && reservado.operacao() == alvo.operacao()
                && reservado.revisao() == alvo.revisaoOperacao() && reservado.geracao() > alvo.geracao()
                && seguranca != null && sha256.equals(seguranca.artefatoSha256())
                && plano.destino().localizacao() == seguranca.localizacaoDestino()
                && plano.destino().instancia().equals(seguranca.instanciaDestino())
                && ControleReconciliacaoSegurancaTenant.podeConfirmar(reservado, ancorado, seguranca)
                && diario != null
                && diario.pisosVinculoConfirmados(ancorado).filter(
                        seguranca.revisoesVinculo().pisosAutenticados()::equals).isPresent()
                && compativelAposDrenagem(plano, alvo, drenagem, destino, catalogo, pools)
                && revisoesVinculoConferem(plano, seguranca.revisoesVinculo(), destino, expira)
                && diario.marcadoresNegativosDaRecuperacao(ancorado)
                        .filter(marcadores -> marcadoresConferem(plano, destino, ancorado.tenant(), marcadores, expira))
                        .isPresent()
                && expira - System.nanoTime() > 0
                && catalogo.contarContencaoRecuperacao(alvo.tenant(), alvo.revisaoCatalogo(), alvo.localizacao()) == 1
                && expira - System.nanoTime() > 0;
    }

    /** Confere o candidato pela fonte segregada, sem substituir a atestação de autorizações efetivas. */
    static boolean revisoesPerfisConferem(
            java.util.Map<ControleReconciliacaoSegurancaTenant.IdentidadePerfil, Long> pisos,
            java.util.Map<ControleReconciliacaoSegurancaTenant.IdentidadePerfil, Long> pisosAutenticados,
            java.util.Map<ControleReconciliacaoSegurancaTenant.IdentidadePerfil, Long> revisoesAutenticadas,
            DataSource destino, long expira) {
        if (pisos == null || !pisos.equals(pisosAutenticados) || revisoesAutenticadas == null
                || !pisos.keySet().equals(revisoesAutenticadas.keySet()) || destino == null) {
            return false;
        }
        var porTipo = pisos.keySet().stream().collect(java.util.stream.Collectors.groupingBy(
                ControleReconciliacaoSegurancaTenant.IdentidadePerfil::tipo));
        var observadas = new java.util.HashMap<ControleReconciliacaoSegurancaTenant.IdentidadePerfil, Long>();
        try (var conexao = destino.getConnection()) {
            for (var grupo : porTipo.entrySet()) {
                String sql = switch (grupo.getKey()) {
                    case PERFIL -> """
                            SELECT p.id, p.id_organizacao, p.revisao_seguranca FROM perfil p
                            WHERE p.id IN (
                            """;
                    case USUARIO_PERFIL -> """
                            SELECT v.id, p.id_organizacao, v.revisao_seguranca
                            FROM usuario_perfil v JOIN perfil p ON p.id = v.id_perfil
                            JOIN usuario_organizacao u ON u.id = v.id_usuario_organizacao
                                AND u.id_organizacao = p.id_organizacao
                            WHERE v.id IN (
                            """;
                    case PERFIL_PERMISSAO -> """
                            SELECT v.id, p.id_organizacao, v.revisao_seguranca
                            FROM perfil_permissao v JOIN perfil p ON p.id = v.id_perfil
                            WHERE v.id IN (
                            """;
                    default -> throw new IllegalArgumentException("Tipo de piso invalido.");
                };
                var ids = grupo.getValue().stream()
                        .map(ControleReconciliacaoSegurancaTenant.IdentidadePerfil::id).distinct().sorted().toList();
                if (ids.size() != grupo.getValue().size()) {
                    return false;
                }
                for (int inicio = 0; inicio < ids.size(); inicio += 128) {
                    var pagina = ids.subList(inicio, Math.min(inicio + 128, ids.size()));
                    var parametros = String.join(",", java.util.Collections.nCopies(pagina.size(), "?"));
                    try (var consulta = conexao.prepareStatement(sql + parametros + ")")) {
                        SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                        for (int indice = 0; indice < pagina.size(); indice++) {
                            consulta.setLong(indice + 1, pagina.get(indice));
                        }
                        try (var linhas = consulta.executeQuery()) {
                            while (linhas.next()) {
                                var identidade = new ControleReconciliacaoSegurancaTenant.IdentidadePerfil(
                                        grupo.getKey(), linhas.getLong(1), linhas.getLong(2));
                                long revisao = linhas.getLong(3);
                                if (revisao <= 0 || observadas.putIfAbsent(identidade, revisao) != null) {
                                    return false;
                                }
                            }
                        }
                    }
                }
            }
            return expira - System.nanoTime() > 0 && ControleReconciliacaoSegurancaTenant.pisosDePerfilConferem(
                    pisos, pisosAutenticados, revisoesAutenticadas, observadas);
        } catch (SQLException | RuntimeException falha) {
            return false;
        }
    }


    private static boolean revisoesVinculoConferem(Plano plano, ControleReconciliacaoSegurancaTenant.RevisoesVinculo evidencia,
            DataSource destino, long expira) {
        if (expira - System.nanoTime() <= 0) {
            return false;
        }
        var pisos = evidencia.pisosAutenticados();
        var ids = pisos.keySet().stream().map(ControleReconciliacaoSegurancaTenant.IdentidadeVinculo::vinculo)
                .distinct().sorted().toList();
        if (ids.size() != pisos.size() || ids.size() > 10_000) {
            return false;
        }
        var observadas = new java.util.HashMap<ControleReconciliacaoSegurancaTenant.IdentidadeVinculo, Long>();
        try (var conexao = destino.getConnection()) {
            try (var consulta = conexao.createStatement()) {
                SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                try (var linha = consulta.executeQuery("SELECT DATABASE(), @@server_uuid")) {
                    if (!linha.next() || !plano.destino().banco().equals(linha.getString(1))
                            || !plano.destino().instancia().toString().equalsIgnoreCase(linha.getString(2))
                            || linha.next()) {
                        return false;
                    }
                }
            }
            for (int inicio = 0; inicio < ids.size(); inicio += 128) {
                var pagina = ids.subList(inicio, Math.min(inicio + 128, ids.size()));
                String parametros = String.join(",", java.util.Collections.nCopies(pagina.size(), "?"));
                try (var consulta = conexao.prepareStatement("""
                        SELECT id, id_usuario, id_organizacao, revisao_seguranca
                        FROM usuario_organizacao WHERE id IN (
                        """ + parametros + ")")) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                    for (int indice = 0; indice < pagina.size(); indice++) {
                        consulta.setLong(indice + 1, pagina.get(indice));
                    }
                    try (var linhas = consulta.executeQuery()) {
                        while (linhas.next()) {
                            var identidade = new ControleReconciliacaoSegurancaTenant.IdentidadeVinculo(
                                    linhas.getLong(1), linhas.getLong(2), linhas.getLong(3));
                            long revisao = linhas.getLong(4);
                            if (linhas.wasNull() || revisao <= 0 || observadas.putIfAbsent(identidade, revisao) != null) {
                                return false;
                            }
                        }
                    }
                }
            }
            return expira - System.nanoTime() > 0 && observadas.size() == pisos.size()
                    && pisos.entrySet().stream().allMatch(piso ->
                            observadas.getOrDefault(piso.getKey(), 0L) >= piso.getValue()
                            && java.util.Objects.equals(observadas.get(piso.getKey()),
                                    evidencia.observadasNoDestino().get(piso.getKey())));
        } catch (SQLException | RuntimeException falha) {
            return false;
        }
    }

    private static boolean marcadoresConferem(Plano plano, DataSource destino, long tenant,
            java.util.Map<java.util.UUID, String> esperados, long expira) {
        if (expira - System.nanoTime() <= 0) {
            return false;
        }
        try (var conexao = destino.getConnection()) {
            try (var consulta = conexao.createStatement()) {
                SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                try (var linha = consulta.executeQuery("SELECT DATABASE(), @@server_uuid")) {
                    if (!linha.next() || !plano.destino().banco().equals(linha.getString(1))
                            || !plano.destino().instancia().toString().equalsIgnoreCase(linha.getString(2)) || linha.next()) {
                        return false;
                    }
                }
            }
            var eventos = esperados.keySet().stream().sorted().toList();
            for (int inicio = 0; inicio < eventos.size(); inicio += 128) {
                var pagina = eventos.subList(inicio, Math.min(inicio + 128, eventos.size()));
                var faltantes = new java.util.HashSet<>(pagina);
                String parametros = String.join(",", java.util.Collections.nCopies(pagina.size(), "?"));
                try (var consulta = conexao.prepareStatement("""
                        SELECT evento_id, recibo_sha256 FROM tenant_recibo_alteracao_seguranca
                        WHERE tenant_id = ? AND tipo = 'VINCULO_ORGANIZACIONAL' AND resultado = 'NAO_EXECUTADA'
                          AND evento_id IN (
                        """ + parametros + ")")) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                    consulta.setLong(1, tenant);
                    for (int indice = 0; indice < pagina.size(); indice++) {
                        var evento = pagina.get(indice);
                        consulta.setBytes(indice + 2, java.nio.ByteBuffer.allocate(16)
                                .putLong(evento.getMostSignificantBits()).putLong(evento.getLeastSignificantBits()).array());
                    }
                    try (var linhas = consulta.executeQuery()) {
                        while (linhas.next()) {
                            byte[] id = linhas.getBytes(1);
                            byte[] recibo = linhas.getBytes(2);
                            if (id == null || id.length != 16 || recibo == null || recibo.length != 32) {
                                return false;
                            }
                            var buffer = java.nio.ByteBuffer.wrap(id);
                            var evento = new java.util.UUID(buffer.getLong(), buffer.getLong());
                            if (!faltantes.remove(evento) || !java.security.MessageDigest.isEqual(
                                    java.util.HexFormat.of().parseHex(esperados.get(evento)), recibo)) {
                                return false;
                            }
                        }
                    }
                }
                if (!faltantes.isEmpty()) {
                    return false;
                }
            }
            return expira - System.nanoTime() > 0;
        } catch (SQLException | RuntimeException falha) {
            return false;
        }
    }

    public boolean compativel(Plano plano, DataSource destino) {
        if (plano == null || destino == null) {
            return false;
        }
        try (var conexao = destino.getConnection(); var consulta = conexao.createStatement()) {
            consulta.setQueryTimeout(3);
            try (var linha = consulta.executeQuery("SELECT DATABASE(), @@server_uuid")) {
                if (!linha.next() || !plano.destino().banco().equals(linha.getString(1))
                        || !plano.destino().instancia().toString().equalsIgnoreCase(linha.getString(2))) {
                    return false;
                }
            }
        } catch (SQLException | RuntimeException falha) {
            return false;
        }
        try {
            schema.validar(destino, plano.destino().banco(), plano.versaoFlyway());
            return true;
        } catch (RuntimeException falha) {
            return false;
        }
    }
}
