package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/** A intenção deve ser confirmada no catálogo antes da alteração empresarial. */
@Service
public class DiarioRevogacaoTenant {

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @org.springframework.beans.factory.annotation.Autowired
    private com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia origem;

    private final ObjectProvider<Autenticador> autenticadores;
    private final TransactionTemplate transacao;

    public DiarioRevogacaoTenant(ObjectProvider<Autenticador> autenticadores,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager gerenciador) {
        this.autenticadores = autenticadores;
        transacao = new TransactionTemplate(gerenciador);
        transacao.setTimeout(4);
    }

    public OptionalLong registrar(Evento evento, byte[] prova) {
        if (evento == null || !foraDaTransacao() || !provaValida(prova)) {
            return OptionalLong.empty();
        }
        var autenticador = autenticadores.getIfAvailable();
        if (autenticador == null || !autenticador.intencaoAutorizada(evento, prova.clone())) {
            return OptionalLong.empty();
        }
        Long sequencia = transacao.execute(status -> inserir(evento));
        return sequencia == null ? OptionalLong.empty() : OptionalLong.of(sequencia);
    }

    public boolean confirmar(Evento evento, String recibo, byte[] prova) {
        return confirmar(evento, recibo, null, prova, false);
    }

    public boolean confirmar(Evento evento, String recibo, Long revisaoPerfil, byte[] prova) {
        return confirmar(evento, recibo, revisaoPerfil, prova, false);
    }

    /** Confirma apenas mediante recibo autenticado, sem repetir o efeito empresarial. */
    public boolean reconciliar(Evento evento, String recibo, byte[] prova) {
        return reconciliar(evento, recibo, null, prova);
    }

    public boolean reconciliar(Evento evento, String recibo, Long revisaoPerfil, byte[] prova) {
        autorizarRecuperacaoLogout();
        return confirmar(evento, recibo, revisaoPerfil, prova, true);
    }

    private boolean confirmar(Evento evento, String recibo, Long revisaoPerfil, byte[] prova, boolean reconciliacao) {
        if (evento == null || !foraDaTransacao() || !provaValida(prova) || !digestValido(recibo)) {
            return false;
        }
        boolean perfil = evento.tipo() == Tipo.PERFIL || evento.tipo() == Tipo.USUARIO_PERFIL || evento.tipo() == Tipo.PERFIL_PERMISSAO;
        if (perfil ? !com.empresa.erp.domain.acesso.perfil.service.IntencaoRevogacaoPerfil
                .comprovanteCorresponde(evento, recibo, revisaoPerfil) : revisaoPerfil != null) {
            return false;
        }
        if (evento.tipo() == Tipo.CREDENCIAL_USUARIO
                && !com.empresa.erp.domain.usuario.service.EvidenciaAlteracaoCredencial.comprovanteCorresponde(evento, recibo)) {
            return false;
        }
        if (evento.tipo() == Tipo.IDENTIDADE_EXTERNA
                && !com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.service.EvidenciaRevogacaoIdentidadeExterna
                        .corresponde(evento, recibo)) {
            return false;
        }
        var autenticador = autenticadores.getIfAvailable();
        if (autenticador == null || !autenticador.reciboConfirmado(evento, recibo, prova.clone())) {
            return false;
        }
        return Boolean.TRUE.equals(transacao.execute(status -> {
            if (reconciliacao) {
                OperadorCatalogoTenant.exigir(origem, central, ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO);
            }
            if (bloquearMarco(evento.tenant()) == null) {
                return false;
            }
            Object[] persistido = localizar(evento);
            if (!corresponde(evento, persistido) || existeDesfechoNegativo(evento.tenant(), numero(persistido[0]))) {
                return false;
            }
            byte[] hash = HexFormat.of().parseHex(recibo);
            if ("CONFIRMADA".equals(persistido[2])) {
                return Arrays.equals(hash, (byte[]) persistido[3])
                        && Objects.equals(revisaoPerfil, numeroOpcional(persistido[13]));
            }
            exigirUma(central.createNativeQuery("""
                    UPDATE tenant_revogacao_seguranca SET estado = 'CONFIRMADA', recibo_sha256 = :recibo,
                        revisao_perfil_resultante = :revisaoPerfil,
                        confirmado_em = UTC_TIMESTAMP(6)
                    WHERE tenant_id = :tenant AND evento_id = :evento AND estado IN ('INTENCAO', 'INDETERMINADA')
                    """).setParameter("recibo", hash).setParameter("revisaoPerfil", revisaoPerfil).setParameter("tenant", evento.tenant())
                    .setParameter("evento", bytes(evento.id())).executeUpdate());
            return true;
        }));
    }

    public void autorizarRecuperacaoLogout() {
        if (!foraDaTransacao()) {
            throw new IllegalStateException("Recuperacao exige chamada fora de transacao.");
        }
        transacao.executeWithoutResult(status -> OperadorCatalogoTenant.exigir(origem, central,
                ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO));
    }

    public java.util.Optional<Evento> consultarRevogacaoVinculo(long tenant, UUID id) {
        return consultarRevogacaoEmpresarial(tenant, id, Tipo.VINCULO_ORGANIZACIONAL);
    }

    public java.util.Optional<Evento> consultarRevogacaoPerfil(long tenant, UUID id, Tipo tipo) {
        if (tipo != Tipo.PERFIL && tipo != Tipo.USUARIO_PERFIL && tipo != Tipo.PERFIL_PERMISSAO) {
            return java.util.Optional.empty();
        }
        return consultarRevogacaoEmpresarial(tenant, id, tipo);
    }

    public java.util.Optional<Evento> consultarAlteracaoCredencial(long tenant, UUID id) {
        return consultarRevogacaoEmpresarial(tenant, id, Tipo.CREDENCIAL_USUARIO);
    }

    private java.util.Optional<Evento> consultarRevogacaoEmpresarial(long tenant, UUID id, Tipo tipo) {
        if (tenant <= 0 || id == null || !foraDaTransacao()) {
            return java.util.Optional.empty();
        }
        return transacao.execute(status -> {
            OperadorCatalogoTenant.exigir(origem, central, ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO);
            var linha = (Object[]) central.createNativeQuery("""
                    SELECT alvo_id, relacionado_id, organizacao_id, autor_empresarial_id, revisao_produtor, digest_intencao
                    FROM tenant_revogacao_seguranca
                    WHERE tenant_id = :tenant AND evento_id = :evento
                      AND tipo = :tipo AND origem_evento = 'EMPRESARIAL'
                    """).setParameter("tenant", tenant).setParameter("evento", bytes(id))
                    .setParameter("tipo", tipo.name()).getSingleResultOrNull();
            return linha == null ? java.util.Optional.empty() : java.util.Optional.of(new Evento(tenant, id,
                    tipo, numero(linha[0]), linha[1] == null ? null : numero(linha[1]),
                    linha[2] == null ? null : numero(linha[2]), Origem.EMPRESARIAL,
                    null, numero(linha[3]), null, numero(linha[4]), HexFormat.of().formatHex((byte[]) linha[5])));
        });
    }

    /** Preserva a intenção quando a observação não comprova o efeito. */
    public void marcarRevogacaoIndeterminada(Evento evento) {
        if (evento == null || (evento.tipo() != Tipo.SESSAO && evento.tipo() != Tipo.VINCULO_ORGANIZACIONAL)
                || evento.origem() != Origem.EMPRESARIAL
                || !foraDaTransacao()) {
            throw new IllegalArgumentException("Evento de recuperacao invalido.");
        }
        transacao.executeWithoutResult(status -> {
            OperadorCatalogoTenant.exigir(origem, central, ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO);
            if (bloquearMarco(evento.tenant()) == null) {
                return;
            }
            Object[] persistido = localizar(evento);
            if (corresponde(evento, persistido) && "INTENCAO".equals(persistido[2])
                    && !existeDesfechoNegativo(evento.tenant(), numero(persistido[0]))) {
                exigirUma(central.createNativeQuery("""
                        UPDATE tenant_revogacao_seguranca SET estado = 'INDETERMINADA'
                        WHERE tenant_id = :tenant AND evento_id = :evento AND estado = 'INTENCAO'
                        """).setParameter("tenant", evento.tenant()).setParameter("evento", bytes(evento.id())).executeUpdate());
            }
        });
    }

    /** Lista intenções de logout sem executar o efeito empresarial. */
    public java.util.List<LogoutPendente> listarLogoutPendente(long tenant, long apos, int limite) {
        if (tenant <= 0 || apos < 0 || limite < 1 || limite > 128 || !foraDaTransacao()) {
            throw new IllegalArgumentException("Pagina de revogacoes invalida.");
        }
        return transacao.execute(status -> {
            OperadorCatalogoTenant.exigir(origem, central, ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO);
            return ((java.util.List<?>) central.createNativeQuery("""
                SELECT sequencia, alvo_id, relacionado_id, revisao_produtor, autor_empresarial_id, evento_id, digest_intencao
                FROM tenant_revogacao_seguranca
                WHERE tenant_id = :tenant AND sequencia > :apos
                  AND estado IN ('INTENCAO', 'INDETERMINADA')
                  AND tipo = 'SESSAO' AND origem_evento = 'EMPRESARIAL' AND autor_empresarial_id IS NOT NULL
                ORDER BY sequencia
                """).setParameter("tenant", tenant).setParameter("apos", apos)
                .setMaxResults(limite).getResultList()).stream().map(linha -> {
                    Object[] campos = (Object[]) linha;
                    var id = ByteBuffer.wrap((byte[]) campos[5]);
                    return new LogoutPendente(numero(campos[0]), numero(campos[1]), numero(campos[2]),
                            numero(campos[3]), numero(campos[4]), new UUID(id.getLong(), id.getLong()),
                            HexFormat.of().formatHex((byte[]) campos[6]));
                }).toList();
        });
    }

    public record LogoutPendente(long sequencia, long usuario, long sessao, long geracao, long ator, UUID eventoId, String digestIntencao) {
    }

    public java.util.Optional<java.util.Map<ControleReconciliacaoSegurancaTenant.IdentidadeVinculo, Long>>
            pisosVinculoConfirmados(ControleReconciliacaoSegurancaTenant.Marco marco) {
        if (marco == null || !foraDaTransacao()) {
            return java.util.Optional.empty();
        }
        return transacao.execute(status -> {
            OperadorCatalogoTenant.exigir(origem, central, CatalogoManutencaoTenant.AUTORIDADE);
            if (central.createNativeQuery("""
                    SELECT tenant_id FROM tenant_marco_seguranca
                    WHERE tenant_id = :tenant AND ancora_id = :ancora AND ancora_versao IS NOT NULL
                      AND maior_geracao = :geracao AND ultima_sequencia = :sequencia FOR UPDATE
                    """).setParameter("tenant", marco.tenant()).setParameter("ancora", bytes(marco.ancora()))
                    .setParameter("geracao", marco.geracao()).setParameter("sequencia", marco.ultimaSequencia())
                    .getSingleResultOrNull() == null) {
                return java.util.Optional.empty();
            }
            Object[] cobertura = (Object[]) central.createNativeQuery("""
                    SELECT COUNT(*), COUNT(CASE WHEN r.estado = 'CONFIRMADA' OR d.sequencia IS NOT NULL THEN 1 END),
                           COUNT(CASE WHEN r.tipo IN ('PERFIL', 'USUARIO_PERFIL', 'PERFIL_PERMISSAO', 'CREDENCIAL_USUARIO', 'IDENTIDADE_EXTERNA') THEN 1 END)
                    FROM tenant_revogacao_seguranca r
                    LEFT JOIN tenant_revogacao_desfecho d ON d.tenant_id = r.tenant_id AND d.sequencia = r.sequencia
                    WHERE r.tenant_id = :tenant AND r.sequencia <= :sequencia
                    """).setParameter("tenant", marco.tenant()).setParameter("sequencia", marco.ultimaSequencia())
                    .getSingleResult();
            // A reconciliação atual ainda só compara pisos de vínculos organizacionais.
            if (numero(cobertura[0]) != marco.ultimaSequencia() || numero(cobertura[1]) != marco.ultimaSequencia()
                    || numero(cobertura[2]) != 0) {
                return java.util.Optional.empty();
            }
            var linhas = central.createNativeQuery("""
                    SELECT relacionado_id, alvo_id, organizacao_id, MAX(revisao_produtor)
                    FROM tenant_revogacao_seguranca
                    WHERE tenant_id = :tenant AND sequencia <= :sequencia
                      AND tipo = 'VINCULO_ORGANIZACIONAL' AND estado = 'CONFIRMADA'
                    GROUP BY relacionado_id, alvo_id, organizacao_id
                    """).setParameter("tenant", marco.tenant()).setParameter("sequencia", marco.ultimaSequencia())
                    .setMaxResults(10_001).getResultList();
            if (linhas.size() > 10_000) {
                return java.util.Optional.empty();
            }
            var pisos = new java.util.HashMap<ControleReconciliacaoSegurancaTenant.IdentidadeVinculo, Long>();
            for (Object valor : linhas) {
                Object[] linha = (Object[]) valor;
                var identidade = new ControleReconciliacaoSegurancaTenant.IdentidadeVinculo(
                        numero(linha[0]), numero(linha[1]), numero(linha[2]));
                pisos.put(identidade, Math.incrementExact(numero(linha[3])));
            }
            return java.util.Optional.of(java.util.Map.copyOf(pisos));
        });
    }

    /**
     * Retrato do diário para comparação com um compromisso autenticado fora do backup.
     * A sequência sozinha não identifica os desfechos.
     */
    public java.util.Optional<String> compromissoDesfechos(ControleReconciliacaoSegurancaTenant.Marco marco) {
        return compromissoDesfechos(marco, linha -> true);
    }

    /** Somente publica pisos quando o compromisso autenticado coincide com o retrato relido. */
    java.util.Optional<java.util.Map<PisoConta, Long>> pisosContasConfirmados(
            ControleReconciliacaoSegurancaTenant.Marco marco, String compromissoAutenticado) {
        if (!digestValido(compromissoAutenticado)) {
            return java.util.Optional.empty();
        }
        var pisos = new java.util.HashMap<PisoConta, Long>();
        return compromissoDesfechos(marco, linha -> acumularPisoConta(marco, linha, pisos))
                .filter(compromissoAutenticado::equals).map(digest -> java.util.Map.copyOf(pisos));
    }

    private static boolean acumularPisoConta(ControleReconciliacaoSegurancaTenant.Marco marco, Object[] linha,
            java.util.Map<PisoConta, Long> pisos) {
        boolean credencial = "CREDENCIAL_USUARIO".equals(linha[2]);
        if (!credencial && !"IDENTIDADE_EXTERNA".equals(linha[2])) {
            return true;
        }
        if (linha[11] == null || !"EMPRESARIAL".equals(linha[13]) || linha[5] == null) {
            return false;
        }
        var id = ByteBuffer.wrap(HexFormat.of().parseHex((String) linha[1]));
        var evento = new Evento(marco.tenant(), new UUID(id.getLong(), id.getLong()), Tipo.valueOf((String) linha[2]),
                numero(linha[10]), null, null, Origem.EMPRESARIAL, null, numero(linha[11]), null,
                numero(linha[12]), ((String) linha[3]).toLowerCase(java.util.Locale.ROOT));
        String recibo = ((String) linha[5]).toLowerCase(java.util.Locale.ROOT);
        boolean valido = credencial
                ? evento.alvo() == evento.atorEmpresarial()
                        && com.empresa.erp.domain.usuario.service.EvidenciaAlteracaoCredencial.comprovanteCorresponde(evento, recibo)
                : com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.service.EvidenciaRevogacaoIdentidadeExterna
                        .corresponde(evento, recibo);
        var identidade = new PisoConta(evento.tipo(), evento.alvo(), evento.atorEmpresarial());
        if (!valido || (pisos.size() >= 50_000 && !pisos.containsKey(identidade))) {
            return false;
        }
        pisos.merge(identidade, Math.incrementExact(evento.revisao()), Math::max);
        return true;
    }

    public record PisoConta(Tipo tipo, long alvo, long titular) {}

    private java.util.Optional<String> compromissoDesfechos(ControleReconciliacaoSegurancaTenant.Marco marco,
            java.util.function.Predicate<Object[]> validarLinha) {
        if (marco == null || !foraDaTransacao()) {
            return java.util.Optional.empty();
        }
        return transacao.execute(status -> {
            OperadorCatalogoTenant.exigir(origem, central, CatalogoManutencaoTenant.AUTORIDADE);
            if (central.createNativeQuery("""
                    SELECT tenant_id FROM tenant_marco_seguranca
                    WHERE tenant_id = :tenant AND ancora_id = :ancora AND ancora_versao IS NOT NULL
                      AND maior_geracao = :geracao AND ultima_sequencia = :sequencia FOR UPDATE
                    """).setParameter("tenant", marco.tenant()).setParameter("ancora", bytes(marco.ancora()))
                    .setParameter("geracao", marco.geracao()).setParameter("sequencia", marco.ultimaSequencia())
                    .getSingleResultOrNull() == null) {
                return java.util.Optional.empty();
            }
            long prazo = System.nanoTime() + java.time.Duration.ofSeconds(4).toNanos();
            return calcularCompromisso(marco, sequencia -> central.createNativeQuery("""
                        SELECT r.sequencia, HEX(r.evento_id), r.tipo, HEX(r.digest_intencao), r.estado,
                               HEX(r.recibo_sha256), r.revisao_perfil_resultante, d.desfecho,
                               HEX(d.bloqueio_sha256), HEX(d.evidencia_sha256),
                               r.alvo_id, r.autor_empresarial_id, r.revisao_produtor, r.origem_evento
                        FROM tenant_revogacao_seguranca r
                        LEFT JOIN tenant_revogacao_desfecho d ON d.tenant_id = r.tenant_id AND d.sequencia = r.sequencia
                        WHERE r.tenant_id = :tenant AND r.sequencia > :cursor AND r.sequencia <= :sequencia
                        ORDER BY r.sequencia
                        """).setParameter("tenant", marco.tenant()).setParameter("sequencia", marco.ultimaSequencia())
                        .setParameter("cursor", sequencia).setMaxResults(256).getResultList(), () -> prazo - System.nanoTime() > 0, validarLinha);
        });
    }

    static java.util.Optional<String> calcularCompromisso(ControleReconciliacaoSegurancaTenant.Marco marco,
            java.util.function.LongFunction<java.util.List<?>> pagina, java.util.function.BooleanSupplier vigente) {
        return calcularCompromisso(marco, pagina, vigente, linha -> true);
    }

    private static java.util.Optional<String> calcularCompromisso(ControleReconciliacaoSegurancaTenant.Marco marco,
            java.util.function.LongFunction<java.util.List<?>> pagina, java.util.function.BooleanSupplier vigente,
            java.util.function.Predicate<Object[]> validarLinha) {
        final java.security.MessageDigest sha;
        try {
            sha = java.security.MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Digest do diario indisponivel.", falha);
        }
        var dados = new StringBuilder("dpt-desfechos-v1|").append(marco.tenant()).append('|')
                .append(marco.operacao()).append('|').append(marco.revisao()).append('|')
                .append(marco.geracao()).append('|').append(marco.ultimaSequencia()).append('|')
                .append(marco.ancora()).append('\n');
        sha.update(dados.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        long sequencia = 0;
        while (sequencia < marco.ultimaSequencia()) {
            if (!vigente.getAsBoolean()) { return java.util.Optional.empty(); }
            var linhas = pagina.apply(sequencia);
            if (linhas.isEmpty() || linhas.size() > 256) {
                return java.util.Optional.empty();
            }
            for (Object valor : linhas) {
                Object[] linha = (Object[]) valor;
                boolean filho = "USUARIO_PERFIL".equals(linha[2]) || "PERFIL_PERMISSAO".equals(linha[2]);
                boolean confirmado = "CONFIRMADA".equals(linha[4]) && linha[5] != null && linha[7] == null
                        && (!filho || (linha[6] != null && numero(linha[6]) > 0));
                boolean encerrado = !"CONFIRMADA".equals(linha[4]) && "VINCULO_ORGANIZACIONAL".equals(linha[2])
                        && "NAO_EXECUTADA".equals(linha[7]) && linha[8] != null && linha[9] != null;
                if (sequencia >= marco.ultimaSequencia() || numero(linha[0]) != ++sequencia || (!confirmado && !encerrado) || !validarLinha.test(linha)) {
                    return java.util.Optional.empty();
                }
                var linhaCanonica = new StringBuilder();
                for (int coluna = 0; coluna < 10; coluna++) {
                    linhaCanonica.append(Objects.toString(linha[coluna], "")).append('|');
                }
                linhaCanonica.append('\n');
                sha.update(linhaCanonica.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
        }
        return vigente.getAsBoolean() ? java.util.Optional.of(HexFormat.of().formatHex(sha.digest()))
                : java.util.Optional.empty();
    }

    /** Consulta apenas uma intenção já registrada; o marcador empresarial continua sendo a barreira. */
    public boolean permiteMarcarNaoExecutada(Evento evento) {
        if (evento == null || evento.tipo() != Tipo.VINCULO_ORGANIZACIONAL || !foraDaTransacao()) {
            return false;
        }
        return Boolean.TRUE.equals(transacao.execute(status -> {
            if (bloquearMarco(evento.tenant()) == null) {
                return false;
            }
            Object[] persistido = localizar(evento);
            return corresponde(evento, persistido) && !"CONFIRMADA".equals(persistido[2])
                    && !existeDesfechoNegativo(evento.tenant(), numero(persistido[0]));
        }));
    }

    public boolean concluirNaoExecutada(Evento evento, EncerramentoSemEfeitoVinculo.Observacao observacao,
            EncerramentoSemEfeitoVinculo.Destino destino, byte[] prova) {
        autorizarRecuperacaoLogout();
        var autenticador = autenticadores.getIfAvailable();
        if (autenticador == null || !provaValida(prova)
                || !EncerramentoSemEfeitoVinculo.corresponde(evento, observacao, destino)
                || !autenticador.ausenciaDeEfeitoConfirmada(evento, observacao, destino, prova.clone())) {
            return false;
        }
        byte[] evidencia;
        try {
            evidencia = java.security.MessageDigest.getInstance("SHA-256").digest(prova);
        } catch (java.security.NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Digest de evidencia indisponivel.");
        }
        return Boolean.TRUE.equals(transacao.execute(status -> {
            long ator = OperadorCatalogoTenant.exigir(origem, central, ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO);
            if (bloquearMarco(evento.tenant()) == null) {
                return false;
            }
            Object[] persistido = localizar(evento);
            if (!corresponde(evento, persistido) || "CONFIRMADA".equals(persistido[2])) {
                return false;
            }
            long sequencia = numero(persistido[0]);
            byte[] bloqueio = HexFormat.of().parseHex(observacao.bloqueioSha256());
            Object[] existente = (Object[]) central.createNativeQuery("""
                    SELECT localizacao_id, instancia_uuid, revisao_catalogo, revisao_observada, bloqueio_sha256
                    FROM tenant_revogacao_desfecho WHERE tenant_id = :tenant AND sequencia = :sequencia
                    """).setParameter("tenant", evento.tenant()).setParameter("sequencia", sequencia).getSingleResultOrNull();
            if (existente != null) {
                return numero(existente[0]) == destino.localizacao()
                        && Arrays.equals((byte[]) existente[1], bytes(destino.instancia()))
                        && numero(existente[2]) == destino.revisaoCatalogo()
                        && numero(existente[3]) == observacao.revisaoObservada()
                        && Arrays.equals((byte[]) existente[4], bloqueio);
            }
            if (central.createNativeQuery("""
                    SELECT id FROM tenant WHERE id = :tenant AND localizacao_banco_tenant_id = :localizacao
                      AND revisao_catalogo = :revisao FOR UPDATE
                    """).setParameter("tenant", evento.tenant()).setParameter("localizacao", destino.localizacao())
                    .setParameter("revisao", destino.revisaoCatalogo()).getSingleResultOrNull() == null) {
                return false;
            }
            exigirUma(central.createNativeQuery("""
                    INSERT INTO tenant_revogacao_desfecho
                        (tenant_id, sequencia, desfecho, ator_id, localizacao_id, instancia_uuid,
                         revisao_catalogo, revisao_observada, bloqueio_sha256, evidencia_sha256)
                    VALUES (:tenant, :sequencia, 'NAO_EXECUTADA', :ator, :localizacao, :instancia,
                            :catalogo, :observada, :bloqueio, :evidencia)
                    """).setParameter("tenant", evento.tenant()).setParameter("sequencia", sequencia)
                    .setParameter("ator", ator).setParameter("localizacao", destino.localizacao())
                    .setParameter("instancia", bytes(destino.instancia())).setParameter("catalogo", destino.revisaoCatalogo())
                    .setParameter("observada", observacao.revisaoObservada()).setParameter("bloqueio", bloqueio)
                    .setParameter("evidencia", evidencia).executeUpdate());
            return true;
        }));
    }

    private boolean existeDesfechoNegativo(long tenant, long sequencia) {
        return central.createNativeQuery("""
                SELECT sequencia FROM tenant_revogacao_desfecho WHERE tenant_id = :tenant AND sequencia = :sequencia
                """).setParameter("tenant", tenant).setParameter("sequencia", sequencia).getSingleResultOrNull() != null;
    }

    public java.util.Optional<java.util.Map<UUID, String>> marcadoresNegativosDaRecuperacao(
            ControleReconciliacaoSegurancaTenant.Marco marco) {
        return registrosNegativosDaRecuperacao(marco).map(registros -> registros.stream().collect(
                java.util.stream.Collectors.toUnmodifiableMap(registro -> registro.evento().id(), MarcadorRecuperacao::digest)));
    }

    public record MarcadorRecuperacao(Evento evento, String digest) {
    }

    public java.util.Optional<java.util.List<MarcadorRecuperacao>> registrosNegativosDaRecuperacao(
            ControleReconciliacaoSegurancaTenant.Marco marco) {
        if (marco == null || !foraDaTransacao()) {
            return java.util.Optional.empty();
        }
        return transacao.execute(status -> {
            OperadorCatalogoTenant.exigir(origem, central, CatalogoManutencaoTenant.AUTORIDADE);
            if (central.createNativeQuery("""
                    SELECT tenant_id FROM tenant_marco_seguranca WHERE tenant_id = :tenant
                      AND ancora_id = :ancora AND ancora_versao IS NOT NULL
                      AND maior_geracao = :geracao AND ultima_sequencia = :sequencia FOR UPDATE
                    """).setParameter("tenant", marco.tenant()).setParameter("ancora", bytes(marco.ancora()))
                    .setParameter("geracao", marco.geracao()).setParameter("sequencia", marco.ultimaSequencia())
                    .getSingleResultOrNull() == null) {
                return java.util.Optional.empty();
            }
            var linhas = central.createNativeQuery("""
                    SELECT r.evento_id, d.bloqueio_sha256, r.alvo_id, r.relacionado_id, r.organizacao_id,
                           r.autor_empresarial_id, r.revisao_produtor, r.digest_intencao
                    FROM tenant_revogacao_desfecho d
                    JOIN tenant_revogacao_seguranca r ON r.tenant_id = d.tenant_id AND r.sequencia = d.sequencia
                    WHERE d.tenant_id = :tenant AND d.sequencia <= :sequencia AND d.desfecho = 'NAO_EXECUTADA'
                      AND r.tipo = 'VINCULO_ORGANIZACIONAL' AND r.origem_evento = 'EMPRESARIAL'
                    ORDER BY d.sequencia
                    """).setParameter("tenant", marco.tenant()).setParameter("sequencia", marco.ultimaSequencia())
                    .setMaxResults(10_001).getResultList();
            if (linhas.size() > 10_000) {
                return java.util.Optional.empty();
            }
            var marcadores = new java.util.ArrayList<MarcadorRecuperacao>();
            for (Object valor : linhas) {
                Object[] linha = (Object[]) valor;
                var chave = ByteBuffer.wrap((byte[]) linha[0]);
                var evento = new Evento(marco.tenant(), new UUID(chave.getLong(), chave.getLong()),
                        Tipo.VINCULO_ORGANIZACIONAL, numero(linha[2]), numero(linha[3]), numero(linha[4]),
                        Origem.EMPRESARIAL, null, numero(linha[5]), null, numero(linha[6]),
                        HexFormat.of().formatHex((byte[]) linha[7]));
                marcadores.add(new MarcadorRecuperacao(evento, HexFormat.of().formatHex((byte[]) linha[1])));
            }
            return java.util.Optional.of(java.util.List.copyOf(marcadores));
        });
    }

    private Long inserir(Evento evento) {
        Long ultima = bloquearMarco(evento.tenant());
        if (ultima == null) {
            return null;
        }
        Object[] existente = localizar(evento);
        if (existente != null) {
            return corresponde(evento, existente) && !existeDesfechoNegativo(evento.tenant(), numero(existente[0]))
                    ? numero(existente[0]) : null;
        }
        long sequencia = Math.incrementExact(ultima);
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_revogacao_seguranca (tenant_id, sequencia, evento_id, tipo, alvo_id, relacionado_id,
                    organizacao_id, autor_central_id, origem_evento, autor_empresarial_id, autor_sistema,
                    revisao_produtor, digest_intencao)
                VALUES (:tenant, :seq, :evento, :tipo, :alvo, :relacionado, :organizacao, :central, :origem,
                    :empresarial, :sistema, :revisao, :digest)
                """).setParameter("tenant", evento.tenant()).setParameter("seq", sequencia)
                .setParameter("evento", bytes(evento.id())).setParameter("tipo", evento.tipo().name())
                .setParameter("alvo", evento.alvo()).setParameter("relacionado", evento.relacionado())
                .setParameter("organizacao", evento.organizacao()).setParameter("central", evento.atorCentral())
                .setParameter("origem", evento.origem().name()).setParameter("empresarial", evento.atorEmpresarial())
                .setParameter("sistema", evento.atorSistema()).setParameter("revisao", evento.revisao())
                .setParameter("digest", HexFormat.of().parseHex(evento.digest())).executeUpdate());
        exigirUma(central.createNativeQuery("""
                UPDATE tenant_marco_seguranca SET ultima_sequencia = :nova, revisao = revisao + 1,
                    atualizado_em = UTC_TIMESTAMP(6)
                WHERE tenant_id = :tenant AND ultima_sequencia = :anterior
                """).setParameter("nova", sequencia).setParameter("tenant", evento.tenant())
                .setParameter("anterior", ultima).executeUpdate());
        return sequencia;
    }

    private Long bloquearMarco(long tenant) {
        if (central.createNativeQuery("SELECT id FROM tenant WHERE id = :tenant FOR UPDATE")
                .setParameter("tenant", tenant).getSingleResultOrNull() == null) {
            return null;
        }
        Object valor = central.createNativeQuery("""
                SELECT ultima_sequencia FROM tenant_marco_seguranca WHERE tenant_id = :tenant
                  AND ancora_id IS NOT NULL AND ancora_versao IS NOT NULL FOR UPDATE
                """).setParameter("tenant", tenant).getSingleResultOrNull();
        return valor == null ? null : numero(valor);
    }

    private Object[] localizar(Evento evento) {
        return (Object[]) central.createNativeQuery("""
                SELECT sequencia, digest_intencao, estado, recibo_sha256, tipo, alvo_id, relacionado_id,
                       organizacao_id, autor_central_id, origem_evento, autor_empresarial_id, autor_sistema, revisao_produtor,
                       revisao_perfil_resultante
                FROM tenant_revogacao_seguranca WHERE tenant_id = :tenant AND evento_id = :evento FOR UPDATE
                """).setParameter("tenant", evento.tenant()).setParameter("evento", bytes(evento.id())).getSingleResultOrNull();
    }

    private static boolean corresponde(Evento evento, Object[] persistido) {
        return persistido != null && Arrays.equals(HexFormat.of().parseHex(evento.digest()), (byte[]) persistido[1])
                && evento.tipo().name().equals(persistido[4]) && evento.alvo() == numero(persistido[5])
                && Objects.equals(evento.relacionado(), numeroOpcional(persistido[6]))
                && Objects.equals(evento.organizacao(), numeroOpcional(persistido[7]))
                && Objects.equals(evento.atorCentral(), numeroOpcional(persistido[8]))
                && evento.origem().name().equals(persistido[9])
                && Objects.equals(evento.atorEmpresarial(), numeroOpcional(persistido[10]))
                && Objects.equals(evento.atorSistema(), persistido[11]) && evento.revisao() == numero(persistido[12]);
    }

    private static Long numeroOpcional(Object valor) {
        return valor == null ? null : numero(valor);
    }

    private static boolean foraDaTransacao() {
        return !TransactionSynchronizationManager.isSynchronizationActive()
                && !TransactionSynchronizationManager.isActualTransactionActive();
    }

    private static boolean provaValida(byte[] prova) {
        return prova != null && prova.length > 0 && prova.length <= 16 * 1024;
    }

    private static boolean digestValido(String valor) {
        return valor != null && valor.matches("[0-9a-f]{64}");
    }

    private static long numero(Object valor) {
        return ((Number) valor).longValue();
    }

    private static byte[] bytes(UUID chave) {
        return ByteBuffer.allocate(16).putLong(chave.getMostSignificantBits()).putLong(chave.getLeastSignificantBits()).array();
    }

    private static void exigirUma(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Checkpoint do diario nao confirmado.");
        }
    }

    /** Autentica o produtor e vincula a prova a todos os campos do evento, inclusive o digest canônico. */
    public interface Autenticador {
        boolean intencaoAutorizada(Evento evento, byte[] prova);
        boolean reciboConfirmado(Evento evento, String recibo, byte[] prova);

        default boolean ausenciaDeEfeitoConfirmada(Evento evento, EncerramentoSemEfeitoVinculo.Observacao observacao,
                EncerramentoSemEfeitoVinculo.Destino destino, byte[] prova) {
            return false;
        }
    }

    public enum Origem { PLATAFORMA, EMPRESARIAL, SISTEMA }
    public enum Tipo { USUARIO, SESSAO, PERFIL, USUARIO_PERFIL, PERFIL_PERMISSAO,
        VINCULO_ORGANIZACIONAL, CREDENCIAL_USUARIO, IDENTIDADE_EXTERNA }

    public record Evento(long tenant, UUID id, Tipo tipo, long alvo, Long relacionado, Long organizacao,
            Origem origem, Long atorCentral, Long atorEmpresarial, String atorSistema, long revisao, String digest) {
        public Evento {
            Objects.requireNonNull(tipo);
            Objects.requireNonNull(origem);
            boolean atorValido = switch (origem) {
                case PLATAFORMA -> positivo(atorCentral) && atorEmpresarial == null && atorSistema == null;
                case EMPRESARIAL -> atorCentral == null && positivo(atorEmpresarial) && atorSistema == null;
                case SISTEMA -> atorCentral == null && atorEmpresarial == null
                        && atorSistema != null && atorSistema.matches("[A-Z0-9_]{1,40}");
            };
            boolean alvoValido = switch (tipo) {
                case USUARIO, PERFIL, CREDENCIAL_USUARIO, IDENTIDADE_EXTERNA -> relacionado == null && organizacao == null;
                case SESSAO, USUARIO_PERFIL, PERFIL_PERMISSAO -> positivo(relacionado) && organizacao == null;
                case VINCULO_ORGANIZACIONAL -> positivo(relacionado) && positivo(organizacao);
            };
            if (tenant <= 0 || id == null || alvo <= 0 || revisao <= 0 || !digestValido(digest) || !atorValido || !alvoValido) {
                throw new IllegalArgumentException("Evento de revogacao invalido.");
            }
        }

        private static boolean positivo(Long valor) {
            return valor != null && valor > 0;
        }
    }
}
