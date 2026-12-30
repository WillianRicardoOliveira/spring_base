package com.empresa.erp.core.tenant.conexao;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.function.BooleanSupplier;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.function.LongFunction;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import jakarta.validation.Validator;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.security.service.TokenOpacoService;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.identificador.SubdominioTenant;
import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;
import com.empresa.erp.domain.plataforma.organizacao.convite.config.ConviteOrganizacaoProperties;
import com.empresa.erp.domain.plataforma.organizacao.convite.record.ConviteOrganizacaoRecord;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Posse;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.repository.AtivacaoTenantPlataformaRepository.Candidata;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.ValidacaoAtivacaoTenantPort;

import com.empresa.erp.domain.plataforma.tenant.service.AcionadorManutencaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository;

import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort;

import com.empresa.erp.domain.acesso.usuarioSessao.service.ProdutorLogoutTenant;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;
import com.mysql.cj.jdbc.MysqlDataSource;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Implementação restrita ao banco da etapa
 * CRIAR_BANCO. Seu registro exige uma importação explícita em desenvolvimento.
 */
public final class AdaptadorObservacaoProvisionamentoMySql implements EfeitosExternosProvisionamentoTenantPort, ResgateConviteProvisionamentoPort, ValidacaoAtivacaoTenantPort {

    private final RegistroObservacaoProvisionamento registro;
    private final Observador sonda;
    private final OperacaoProvisionamentoTenantPlataformaRepository operacoes;
    private final TransactionTemplate leituraCentral;
    private final Duration prazoMaximo;
    private final Semaphore vagas;
    private final CriadorBancoEmpresarialMySql criador;
    private final CredenciaisProvisionamentoMySql credenciais;
    private final MigradorProvisionamentoTenantMySql migrador;
    private final ValidadorSchemaTenant validadorSchema;
    private final RegistroConviteProvisionamentoMySql registroConvite;
    private final FluxoConviteProvisionamentoMySql fluxoConvite;
    private final AdministradorProvisionamentoMySql administrador;
    private final ContextoOrigemPersistencia origem;
    private final TokenOpacoService tokens;
    private final PasswordEncoder senhas;
    private final Validator validador;
    private final int prazoAposAceiteMillis;
    private long cursorRetencao;
    private final Semaphore vagasRecuperacaoLogout = new Semaphore(1);

    @PersistenceContext(unitName = "plataforma")
    private EntityManager entityManager;

    @org.springframework.beans.factory.annotation.Autowired
    @Qualifier("drenagemEvolucaoTenant")
    private ObjectProvider<ConfiguracaoEvidenciaEncerramentoTenant.FonteDrenagem> drenagensEvolucao;

    @FunctionalInterface
    interface Observador {
        EstadoEfeito observar(MetadadosConexaoTenant destino,
                RegistroObservacaoProvisionamento.Evidencia evidencia, long expira);
    }

    static EstadoEfeito observarAssinada(MetadadosConexaoTenant destino,
            RegistroObservacaoProvisionamento.Evidencia prova, String origem, UUID instancia, Instant agora, long expira) {
        var observacao = prova.observacao();
        if (prova.comprovacao() == RegistroObservacaoProvisionamento.Comprovacao.ADOCAO_CONFIRMADA
                || observacao == null || !observacao.inventarioCompleto() || !origem.equals(observacao.origem())
                || !instancia.equals(prova.servidorUuid())
                || expira - System.nanoTime() <= 0 || agora.isBefore(prova.atestadoEm())
                || !agora.isBefore(prova.validoAte()) || destino.tenantId() != prova.tenantId()
                || destino.localizacaoId() != prova.localizacaoId() || destino.servidorBancoId() != prova.servidorId()
                || !destino.nomeBanco().valor().equals(prova.banco())
                || destino.referenciaSegredo().equals(prova.referenciaObservador())) {
            return EstadoEfeito.INDETERMINADO;
        }
        if (prova.comprovacao() == RegistroObservacaoProvisionamento.Comprovacao.INTENCAO) {
            return observacao.resultado() == EstadoEfeito.AUSENTE_CONFIRMADO
                    ? EstadoEfeito.AUSENTE_CONFIRMADO : EstadoEfeito.INDETERMINADO;
        }
        return switch (observacao.resultado()) {
            case PROPRIEDADE_CONFIRMADA, PARCIAL_CONFIRMADO, CONCLUIDO_CONFIRMADO -> observacao.resultado();
            default -> EstadoEfeito.INDETERMINADO;
        };
    }

    AdaptadorObservacaoProvisionamentoMySql(RegistroObservacaoProvisionamento registro,
            Observador sonda,
            OperacaoProvisionamentoTenantPlataformaRepository operacoes,
            PlatformTransactionManager plataforma, Duration prazoMaximo, int concorrencia,
            CriadorBancoEmpresarialMySql criador, CredenciaisProvisionamentoMySql credenciais,
            ValidadorSchemaTenant validadorSchema, RegistroConviteProvisionamentoMySql registroConvite,
            FluxoConviteProvisionamentoMySql fluxoConvite, ContextoOrigemPersistencia origem, TokenOpacoService tokens,
            int prazoAposAceiteMillis, PasswordEncoder senhas, Validator validador,
            AdministradorProvisionamentoMySql administrador) {
        this.registro = registro;
        this.sonda = sonda;
        this.operacoes = operacoes;
        this.prazoMaximo = prazoMaximo;
        this.criador = criador;
        this.credenciais = credenciais;
        this.validadorSchema = validadorSchema;
        this.registroConvite = registroConvite;
        this.fluxoConvite = fluxoConvite;
        this.origem = origem;
        this.tokens = tokens;
        this.prazoAposAceiteMillis = prazoAposAceiteMillis;
        this.senhas = senhas;
        this.validador = validador;
        this.administrador = administrador;
        this.migrador = credenciais == null ? null : credenciais.migrador(concorrencia);
        vagas = new Semaphore(concorrencia);
        leituraCentral = new TransactionTemplate(plataforma);
        leituraCentral.setReadOnly(true);
        leituraCentral.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        leituraCentral.setTimeout(Math.toIntExact(Math.max(1L, prazoMaximo.toSeconds())));
    }

    @Override
    public boolean consultar(long operacao, String subdominio, String token) {
        return tratarResgate(operacao, subdominio, token, null, false, null);
    }

    @Override
    public boolean aceitar(long operacao, String subdominio, String token, String senha) {
        return tratarResgate(operacao, subdominio, token, senha, true, null);
    }

    /** A reconciliação interna não recebe token e comprova somente um aceite já consumado. */
    @Override
    public boolean reconciliarAceite(long tenantId, long operacao, String subdominio, long geracaoEsperada) {
        if (tenantId <= 0 || geracaoEsperada < 0
                || org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            return false;
        }
        var autenticacao = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (autenticacao == null || !autenticacao.isAuthenticated()
                || !(autenticacao.getPrincipal() instanceof com.empresa.erp.core.security.model.UsuarioAutenticado usuario)
                || usuario.getId() == null || usuario.getId() <= 0 || !usuario.isEnabled() || autenticacao.getAuthorities().stream().noneMatch(autoridade ->
                        autoridade.getAuthority().equals("PLATAFORMA_TENANT_RECONCILIAR"))) {
            return false;
        }
        return tratarResgate(operacao, subdominio, null, null, true,
                new RecuperacaoAceite(tenantId, geracaoEsperada, usuario.getId()));
    }

    java.util.Optional<ProdutorLogoutTenant.LoteRecuperacao> recuperarLogout(long tenant, long cursor, int limite,
            DiarioRevogacaoTenant diario, ProdutorLogoutTenant produtor, ResolvedorCredencialBancoTenantPort segredos,
            PoliticaDestinoTenant politica, ConfiguradorPoolTenant.Parametros parametros, String hostConta, long expira) {
        diario.autorizarRecuperacaoLogout();
        if (cursor < 0 || limite < 1 || limite > 128) {
            return java.util.Optional.empty();
        }
        return comLeituraDeRecibo(tenant, "dpt-leitura-logout:", segredos, politica, parametros, hostConta, expira,
                fonte -> java.util.Optional.of(produtor.recuperarPagina(tenant, cursor, limite,
                        new LeitorReciboLogoutMySql(fonte.destino(), fonte.instancia(), fonte.conta(),
                                fonte.jdbc(), fonte.vigente(), expira))));
    }

    java.util.Optional<String> lerReciboVinculo(DiarioRevogacaoTenant.Evento evento,
            ResolvedorCredencialBancoTenantPort segredos, PoliticaDestinoTenant politica,
            ConfiguradorPoolTenant.Parametros parametros, String hostConta, long expira) {
        if (evento == null || evento.tipo() != DiarioRevogacaoTenant.Tipo.VINCULO_ORGANIZACIONAL) {
            return java.util.Optional.empty();
        }
        return comLeituraDeRecibo(evento.tenant(), "dpt-leitura-vinculo:", segredos, politica, parametros, hostConta, expira,
                fonte -> new LeitorReciboAlteracaoSegurancaMySql(fonte.destino(), fonte.instancia(), fonte.conta(),
                        fonte.jdbc(), fonte.vigente(), expira).ler(evento));
    }

    java.util.Optional<com.empresa.erp.domain.acesso.perfil.service.RevogacaoPerfisTenantService.Comprovante> lerReciboPerfil(DiarioRevogacaoTenant.Evento evento,
            ResolvedorCredencialBancoTenantPort segredos, PoliticaDestinoTenant politica,
            ConfiguradorPoolTenant.Parametros parametros, String hostConta, long expira) {
        if (evento == null || (evento.tipo() != DiarioRevogacaoTenant.Tipo.PERFIL
                && evento.tipo() != DiarioRevogacaoTenant.Tipo.USUARIO_PERFIL
                && evento.tipo() != DiarioRevogacaoTenant.Tipo.PERFIL_PERMISSAO)) {
            return java.util.Optional.empty();
        }
        return comLeituraDeRecibo(evento.tenant(), "dpt-leitura-perfil:", segredos, politica, parametros, hostConta, expira,
                fonte -> new LeitorReciboAlteracaoSegurancaMySql(fonte.destino(), fonte.instancia(), fonte.conta(),
                        fonte.jdbc(), fonte.vigente(), expira).lerPerfil(evento));
    }

    java.util.Optional<String> lerReciboCredencial(DiarioRevogacaoTenant.Evento evento,
            ResolvedorCredencialBancoTenantPort segredos, PoliticaDestinoTenant politica,
            ConfiguradorPoolTenant.Parametros parametros, String hostConta, long expira) {
        if (evento == null || evento.tipo() != DiarioRevogacaoTenant.Tipo.CREDENCIAL_USUARIO) {
            return java.util.Optional.empty();
        }
        return comLeituraDeRecibo(evento.tenant(), "dpt-leitura-credencial:", segredos, politica, parametros, hostConta, expira,
                fonte -> new LeitorReciboAlteracaoSegurancaMySql(fonte.destino(), fonte.instancia(), fonte.conta(),
                        fonte.jdbc(), fonte.vigente(), expira).ler(evento));
    }

    java.util.Optional<String> lerMarcadorVinculo(DiarioRevogacaoTenant.Evento evento,
            com.empresa.erp.domain.plataforma.tenant.service.EncerramentoSemEfeitoVinculo.Destino esperado,
            ResolvedorCredencialBancoTenantPort segredos, PoliticaDestinoTenant politica,
            ConfiguradorPoolTenant.Parametros parametros, String hostConta, long expira) {
        return comLeituraDeRecibo(evento.tenant(), "dpt-leitura-vinculo:", segredos, politica, parametros, hostConta, expira,
                fonte -> esperado.localizacao() == fonte.destino().localizacaoId()
                        && esperado.instancia().equals(fonte.instancia()) && esperado.revisaoCatalogo() == fonte.revisaoCatalogo()
                        ? new LeitorReciboAlteracaoSegurancaMySql(fonte.destino(), fonte.instancia(), fonte.conta(),
                                fonte.jdbc(), fonte.vigente(), expira).lerMarcador(evento)
                        : java.util.Optional.empty());
    }

    private record FonteRecibo(MetadadosConexaoTenant destino, UUID instancia, String conta,
            javax.sql.DataSource jdbc, BooleanSupplier vigente, long revisaoCatalogo) {
    }

    private <T> java.util.Optional<T> comLeituraDeRecibo(long tenant, String prefixo,
            ResolvedorCredencialBancoTenantPort segredos, PoliticaDestinoTenant politica,
            ConfiguradorPoolTenant.Parametros parametros, String hostConta, long expira,
            java.util.function.Function<FonteRecibo, java.util.Optional<T>> leitura) {
        if (tenant <= 0 || prazoEncerrado(expira) || !vagasRecuperacaoLogout.tryAcquire()) {
            return java.util.Optional.empty();
        }
        RecursosFisicosPool recursos = null;
        try {
            var linha = leituraCentral.execute(status -> destinoRecuperacaoLogout(tenant));
            if (linha == null) {
                return java.util.Optional.empty();
            }
            var destino = new MetadadosConexaoTenant(tenant, ((Number) linha[0]).longValue(),
                    ((Number) linha[1]).longValue(), (String) linha[2], ((Number) linha[3]).intValue(),
                    (String) linha[4], (String) linha[5], (String) linha[6]);
            var id = new Identidade(((Number) linha[7]).longValue(), tenant, destino.localizacaoId(), Etapa.CRIAR_BANCO);
            var prova = registro.consultar(id).orElse(null);
            if (prova == null || prova.contas() == null
                    || prova.comprovacao() != RegistroObservacaoProvisionamento.Comprovacao.CRIACAO_CONFIRMADA
                    || operacoes.consultarIntencaoEfeito(id).filter(evento -> evento.corresponde(
                            id, prova.servidorId(), prova.servidorUuid(), prova.banco(),
                            prova.chaveIntencao(), prova.geracaoDespacho(), prova.atestadoEm())).isEmpty()
                    || sonda.observar(destino, prova, expira) != EstadoEfeito.CONCLUIDO_CONFIRMADO) {
                return java.util.Optional.empty();
            }
            String referencia = prefixo + tenant + ":" + destino.localizacaoId();
            var credencial = segredos.resolver(referencia).orElse(null);
            if (credencial == null || credencial.usuario().equalsIgnoreCase(prova.contas().runtime().usuario())
                    || credencial.usuario().equalsIgnoreCase(prova.contas().migration().usuario())
                    || prova.contaObservador().regionMatches(true, 0, credencial.usuario() + "@", 0,
                            credencial.usuario().length() + 1)) {
                return java.util.Optional.empty();
            }
            BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                    && Arrays.equals(linha, leituraCentral.execute(status -> destinoRecuperacaoLogout(tenant)))
                    && registro.consultar(id).filter(prova::equals).isPresent()
                    && segredos.confirmarAutorizacao(referencia, credencial.identificadorVersao());
            if (!vigente.getAsBoolean()) {
                return java.util.Optional.empty();
            }
            var config = ConfiguradorPoolTenant.configurar(destino,
                    politica.paraConexao(destino.servidorBancoId(), destino.hostname().valor(), destino.porta()), credencial,
                    SondaObservacaoProvisionamentoMySql.parametrosLimitados(parametros, expira));
            recursos = ConfiguradorPoolTenant.recursosFisicos(config);
            var fonte = (MysqlDataSource) config.getDataSource();
            fonte.setQueryTimeoutKillsConnection(true);
            return leitura.apply(new FonteRecibo(destino, prova.servidorUuid(),
                    credencial.usuario() + "@" + hostConta, fonte, vigente, ((Number) linha[8]).longValue()));
        } catch (java.sql.SQLException falha) {
            return java.util.Optional.empty();
        } finally {
            if (recursos == null || SondaObservacaoProvisionamentoMySql.fecharTransportes(recursos)) {
                vagasRecuperacaoLogout.release();
            }
        }
    }

    private Object[] destinoRecuperacaoLogout(long tenant) {
        return (Object[]) entityManager.createNativeQuery("""
                SELECT l.id, s.id, s.hostname, s.porta, l.nome_banco, l.referencia_segredo,
                       l.versao_schema_esperada, p.id, t.revisao_catalogo, l.revisao_catalogo, s.revisao_catalogo
                FROM tenant t
                JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                JOIN tenant_ativacao a ON a.tenant_id = t.id
                JOIN tenant_provisionamento_operacao p ON p.id = a.operacao_id AND p.tenant_id = t.id
                    AND p.localizacao_id = l.id AND p.estado = 'CONCLUIDA'
                WHERE t.id = :tenant AND t.estado_ciclo_vida IN ('ATIVO', 'SUSPENSO')
                  AND l.estado_localizacao = 'PRONTA' AND s.estado_servidor = 'ATIVO'
                """).setParameter("tenant", tenant).getSingleResultOrNull();
    }

    public PosseManutencaoTenantRepository.Posse prepararEvolucao(AcionadorManutencaoTenant acionador,
            PosseManutencaoTenantRepository.Posse posse) {
        if (acionador == null || migrador == null || posse == null
                || !("PREFLIGHT".equals(posse.etapa()) || "DRENAGEM".equals(posse.etapa()))
                || origem.getOrigem() != ContextoOrigemPersistencia.Origem.PLATAFORMA
                || !acionador.autorizarObservacao()) {
            return null;
        }
        var chave = posse.chave();
        Object[] linha = leituraCentral.execute(status -> carregarDestinoEvolucao(chave, posse));
        if (linha == null) {
            return null;
        }
        var destino = new MetadadosConexaoTenant(chave.tenant(), ((Number) linha[0]).longValue(),
                ((Number) linha[1]).longValue(), (String) linha[2], ((Number) linha[3]).intValue(),
                (String) linha[4], (String) linha[5], (String) linha[7]);
        var identidade = new Identidade(((Number) linha[9]).longValue(), chave.tenant(), destino.localizacaoId(), Etapa.CRIAR_BANCO);
        var prova = registro.consultar(identidade).orElse(null);
        long expira = System.nanoTime() + prazoMaximo.toNanos();
        if (prova == null || prova.contas() == null
                || sonda.observar(destino, prova, expira) != EstadoEfeito.CONCLUIDO_CONFIRMADO
                || operacoes.consultarIntencaoEfeito(identidade).filter(evento -> evento.corresponde(
                        identidade, prova.servidorId(), prova.servidorUuid(), prova.banco(),
                        prova.chaveIntencao(), prova.geracaoDespacho(), prova.atestadoEm())).isEmpty()) {
            return null;
        }
        BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                && Arrays.equals(linha, leituraCentral.execute(status -> carregarDestinoEvolucao(chave, posse)))
                && registro.consultar(identidade).filter(prova::equals).isPresent();
        String complemento;
        if ("PREFLIGHT".equals(posse.etapa())) {
            if (!migrador.prevalidarEvolucao(destino, prova, (String) linha[6], expira, vigente)) {
                return null;
            }
            complemento = linha[6] + "|" + linha[7];
        } else {
            var fonte = drenagensEvolucao.getIfAvailable();
            if (fonte == null) {
                return null;
            }
            var alvo = new EvidenciaEncerramentoTenantPort.Alvo(chave.operacao(), chave.tenant(), destino.localizacaoId(),
                    ((Number) linha[10]).longValue(), chave.revisao(), ((Number) linha[11]).longValue(),
                    ((Number) linha[12]).longValue(), ((Number) linha[13]).longValue());
            var drenagem = fonte.observarDrenagem(alvo);
            if (!ConfiguracaoEvidenciaEncerramentoTenant.drenagemConcluida(alvo, drenagem)) {
                return null;
            }
            var resumo = new StringBuilder().append(alvo.geracao());
            drenagem.instanciasEsperadas().stream().sorted().forEach(id -> resumo.append('|').append(id.length()).append(':').append(id));
            complemento = resumo.toString();
        }
        if (!vigente.getAsBoolean()) {
            return null;
        }
        return acionador.avancarPreparacaoEvolucao(posse, sha256Evolucao(String.join("|", "dpt-evolucao-preparacao-v1",
                posse.etapa(), Long.toString(chave.operacao()), Long.toString(chave.revisao()),
                digestDestinoEvolucao(prova), (String) linha[8], complemento)));
    }

    public AcionadorManutencaoTenant.Resultado iniciarEvolucao(AcionadorManutencaoTenant acionador,
            PosseManutencaoTenantRepository.Chave chave, int segundos) {
        if (acionador == null || migrador == null || validadorSchema == null) {
            return AcionadorManutencaoTenant.Resultado.INELEGIVEL;
        }
        var posse = acionador.adquirirEvolucao(chave, segundos);
        if (posse != null && "PREFLIGHT".equals(posse.etapa())) {
            posse = prepararEvolucao(acionador, posse);
        }
        if (posse != null && "DRENAGEM".equals(posse.etapa())) {
            posse = prepararEvolucao(acionador, posse);
        }
        return posse == null ? AcionadorManutencaoTenant.Resultado.INELEGIVEL : evoluirSchema(acionador, posse);
    }

    public AcionadorManutencaoTenant.Resultado evoluirSchema(
            AcionadorManutencaoTenant acionador, PosseManutencaoTenantRepository.Posse posse) {
        var inelegivel = AcionadorManutencaoTenant.Resultado.INELEGIVEL;
        if (migrador == null || validadorSchema == null || acionador == null || posse == null
                || !"APLICACAO".equals(posse.etapa())
                || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()
                || origem.getOrigem() != ContextoOrigemPersistencia.Origem.PLATAFORMA
                || !acionador.autorizarObservacao()) {
            return inelegivel;
        }
        var chave = posse.chave();
        Object[] linha = leituraCentral.execute(status -> carregarDestinoEvolucao(chave, posse));
        if (linha == null) {
            return inelegivel;
        }
        var destino = new MetadadosConexaoTenant(chave.tenant(), ((Number) linha[0]).longValue(),
                ((Number) linha[1]).longValue(), (String) linha[2], ((Number) linha[3]).intValue(),
                (String) linha[4], (String) linha[5], (String) linha[7]);
        var identidade = new Identidade(((Number) linha[9]).longValue(), chave.tenant(), destino.localizacaoId(), Etapa.CRIAR_BANCO);
        var prova = registro.consultar(identidade).orElse(null);
        long expira = System.nanoTime() + prazoMaximo.toNanos();
        if (prova == null || prova.contas() == null
                || sonda.observar(destino, prova, expira) != EstadoEfeito.CONCLUIDO_CONFIRMADO
                || operacoes.consultarIntencaoEfeito(identidade).filter(evento -> evento.corresponde(
                        identidade, prova.servidorId(), prova.servidorUuid(), prova.banco(),
                        prova.chaveIntencao(), prova.geracaoDespacho(), prova.atestadoEm())).isEmpty()) {
            return inelegivel;
        }
        var plano = new AcionadorManutencaoTenant.PlanoEvolucao(posse, destino.nomeBanco().valor(),
                (String) linha[6], (String) linha[7], (String) linha[8], digestDestinoEvolucao(prova));
        var executor = migrador.adaptadorEvolucao(destino, prova, expira, validadorSchema, despacho -> acionador.observarEvolucao(plano, despacho));
        var registrada = new PosseManutencaoTenantRepository.Chave(chave.tenant(), chave.operacao(),
                Math.incrementExact(chave.revisao()));
        return acionador.evoluir(posse, plano, (pedido, despacho, posseVigente) -> executor.aplicar(
                pedido, despacho, () -> !prazoEncerrado(expira) && posseVigente.getAsBoolean()
                        && Arrays.equals(linha, leituraCentral.execute(status -> carregarDestinoEvolucao(registrada, posse)))
                        && registro.consultar(identidade).filter(prova::equals).isPresent()));
    }

    private Object[] carregarDestinoEvolucao(PosseManutencaoTenantRepository.Chave chave,
            PosseManutencaoTenantRepository.Posse posse) {
        var executor = posse.executor();
        return (Object[]) entityManager.createNativeQuery("""
                SELECT l.id, s.id, s.hostname, s.porta, l.nome_banco, l.referencia_segredo,
                       m.versao_origem_observada, m.versao_pretendida, LOWER(HEX(m.manifesto_sha256)), p.id,
                       t.revisao_catalogo, r.geracao_empresarial, l.revisao_catalogo, s.revisao_catalogo
                FROM tenant_manutencao_operacao m
                JOIN tenant t ON t.id = m.tenant_id AND t.revisao_catalogo = m.revisao_tenant
                JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                JOIN tenant_revogacao_suspensao r ON r.tenant_id = t.id AND r.revisao_catalogo = t.revisao_catalogo
                JOIN tenant_ativacao a ON a.tenant_id = t.id
                JOIN tenant_provisionamento_operacao p ON p.id = a.operacao_id
                    AND p.tenant_id = t.id AND p.localizacao_id = l.id AND p.estado = 'CONCLUIDA'
                WHERE m.id = :operacao AND m.tenant_id = :tenant AND m.revisao_operacao = :revisao
                  AND m.tipo = 'EVOLUCAO' AND m.etapa = :etapa AND m.estado = 'EM_EXECUCAO'
                  AND m.executor_id = :executor AND m.geracao_posse = :geracao
                  AND m.posse_expira_em > UTC_TIMESTAMP(6) AND m.prazo_execucao_em > UTC_TIMESTAMP(6)
                  AND t.estado_ciclo_vida = 'SUSPENSO' AND t.acesso_habilitado = FALSE
                  AND r.confirmado_em IS NOT NULL AND r.geracao_empresarial > 0
                  AND l.id = m.localizacao_origem_id AND l.id = m.localizacao_destino_id
                  AND l.revisao_catalogo = m.revisao_origem AND l.revisao_catalogo = m.revisao_destino
                  AND l.versao_schema_esperada = m.versao_origem_observada AND l.estado_localizacao = 'PRONTA'
                  AND s.revisao_catalogo = m.revisao_servidor_origem
                  AND s.revisao_catalogo = m.revisao_servidor_destino AND s.estado_servidor = 'ATIVO'
                """).setParameter("operacao", chave.operacao()).setParameter("tenant", chave.tenant())
                .setParameter("revisao", chave.revisao()).setParameter("geracao", posse.geracao())
                .setParameter("etapa", posse.etapa())
                .setParameter("executor", ByteBuffer.allocate(16).putLong(executor.getMostSignificantBits())
                        .putLong(executor.getLeastSignificantBits()).array()).getSingleResultOrNull();
    }

    private static String digestDestinoEvolucao(RegistroObservacaoProvisionamento.Evidencia prova) {
        String dados = String.join("|", "dpt-evolucao-destino-v1", Long.toString(prova.operacaoId()),
                Long.toString(prova.tenantId()), Long.toString(prova.localizacaoId()), Long.toString(prova.servidorId()),
                prova.servidorUuid().toString(), prova.banco(), prova.recursoId().toString(),
                prova.chaveIntencao().toString(), Long.toString(prova.geracaoDespacho()), prova.atestadoEm().toString());
        return sha256Evolucao(dados);
    }

    private static String sha256Evolucao(String dados) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(dados.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Digest de destino indisponivel.");
        }
    }

    private record RecuperacaoAceite(long tenantId, long geracao, long ator) {
        boolean corresponde(Resgate resgate) {
            return resgate.identidade().tenantId() == tenantId && resgate.alvo().geracao() == geracao;
        }
    }

    private boolean tratarResgate(long operacao, String subdominio, String token, String senha,
            boolean aceitar, RecuperacaoAceite recuperacao) {
        try {
            if (fluxoConvite == null || operacao <= 0 || subdominio == null
                    || (recuperacao == null && (token == null || !token.matches("[A-Za-z0-9_-]{43}")))
                    || origem.getOrigem() != ContextoOrigemPersistencia.Origem.PLATAFORMA
                    || !subdominio.equals(new SubdominioTenant(subdominio).valor())) {
                return false;
            }
            String hash = recuperacao != null ? null : tokens.gerarHash(token);
            return dentroDoPrazo(prazoMaximo, expira -> resgatar(operacao, subdominio, hash, senha, expira, aceitar, recuperacao))
                    == EstadoEfeito.CONCLUIDO_CONFIRMADO;
        } catch (RuntimeException falha) {
            return false;
        }
    }

    private EstadoEfeito resgatar(long operacao, String subdominio, String hash, String senha, long expira,
            boolean aceitar, RecuperacaoAceite recuperacao) {
        var resgate = leituraCentral.execute(status -> carregarResgate(operacao, subdominio));
        if (resgate == null || prazoEncerrado(expira)
                || (recuperacao != null && !recuperacao.corresponde(resgate))) {
            return EstadoEfeito.INDETERMINADO;
        }
        var identidade = resgate.identidade();
        var alvo = resgate.alvo();
        var modalidade = operacoes.consultarModalidade(identidadeEm(identidade, resgate.etapa())).orElse(null);
        if (modalidade == null) {
            return EstadoEfeito.INDETERMINADO;
        }
        boolean adocao = modalidade == OperacaoProvisionamentoTenantPlataformaRepository.Modalidade.ADOCAO;
        var identidadeProva = identidadeProvaOnboarding(identidade, modalidade);
        var prova = registro.consultar(identidadeProva).orElse(null);
        BooleanSupplier alvoVigente = () ->
                resgate.corresponde(leituraCentral.execute(status -> carregarResgate(operacao, subdominio)));
        if (prova == null || alvo.convite() == null || credenciais == null
                || (adocao ? conferirLeituraAdocao(identidade, alvo, expira, prova, alvoVigente)
                        : observarCredenciais(identidade, alvo, prova, expira)) != EstadoEfeito.CONCLUIDO_CONFIRMADO
                || operacoes.consultarIntencaoEfeito(identidade).filter(evento ->
                        evento.vinculada(identidade, prova.servidorId(), prova.servidorUuid(), prova.banco())).isEmpty()) {
            return EstadoEfeito.INDETERMINADO;
        }
        var identidadeRegistro = identidadeEm(identidade, Etapa.REGISTRAR_CONVITE);
        var intencao = operacoes.consultarIntencaoEfeito(identidadeRegistro).filter(evento ->
                evento.vinculada(identidadeRegistro, prova.servidorId(), prova.servidorUuid(), prova.banco()));
        if (intencao.isEmpty()) {
            return EstadoEfeito.INDETERMINADO;
        }
        BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                && registro.consultar(identidadeProva).filter(prova::equals).isPresent()
                && alvoVigente.getAsBoolean()
                && !prazoEncerrado(expira);
        if (!aceitar) {
            return fluxoConvite.consultarResgate(identidade, alvo.destino(), prova, alvo.convite(),
                    intencao.orElseThrow(), hash, expira, vigente)
                    ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
        }
        if (prazoAposAceiteMillis <= 0 || !fluxoConvite.aceitarResgate(identidade, alvo.destino(), prova, alvo.convite(),
                intencao.orElseThrow(), hash, expira, vigente,
                recuperacao != null || resgate.etapa() == Etapa.PROVISIONAR_ADMIN,
                () -> protegerSenhaInicial(alvo.convite().emailAdministrador(), senha))) {
            return EstadoEfeito.INDETERMINADO;
        }
        if (resgate.etapa() == Etapa.PROVISIONAR_ADMIN) {
            return EstadoEfeito.CONCLUIDO_CONFIRMADO;
        }
        boolean confirmado = vigente.getAsBoolean() && operacoes.registrarAceiteConfirmado(identidade.operacaoId(),
                identidade.tenantId(), identidade.localizacaoId(), alvo.geracao(), prazoAposAceiteMillis,
                recuperacao == null ? null : recuperacao.ator(), recuperacao == null ? null : alvo.revisao());
        return confirmado ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
    }

    private String protegerSenhaInicial(String email, String senha) {
        if (senha == null || senha.length() > 72 || senha.indexOf(0) >= 0) {
            return null;
        }
        byte[] bytes = senha.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try {
            if (bytes.length > 72 || !validador.validate(new UsuarioRecord(email, senha)).isEmpty()) {
                return null;
            }
            String hash = senhas.encode(senha);
            return hash.matches("\\$2[aby]\\$(1[0-9]|2[0-9]|3[01])\\$[./A-Za-z0-9]{53}") ? hash : null;
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private Resgate carregarResgate(long operacao, String subdominio) {
        Object[] linha = (Object[]) entityManager.createNativeQuery("""
                SELECT operacao.tenant_id, operacao.localizacao_id, operacao.etapa
                FROM tenant_provisionamento_operacao operacao
                JOIN tenant ON tenant.id = operacao.tenant_id
                WHERE operacao.id = :id AND CAST(tenant.subdominio AS BINARY) = CAST(:subdominio AS BINARY)
                  AND tenant.estado_ciclo_vida = 'EM_PROVISIONAMENTO' AND tenant.acesso_habilitado = FALSE
                """).setParameter("id", operacao).setParameter("subdominio", subdominio).getSingleResultOrNull();
        if (linha == null) {
            return null;
        }
        Etapa etapa = Etapa.valueOf((String) linha[2]);
        if (etapa != Etapa.ENVIAR_CONVITE && etapa != Etapa.AGUARDAR_ACEITE && etapa != Etapa.PROVISIONAR_ADMIN) {
            return null;
        }
        var identidade = new Identidade(operacao, ((Number) linha[0]).longValue(),
                ((Number) linha[1]).longValue(), Etapa.ENVIAR_CONVITE);
        Alvo alvo = carregarAlvo(identidade, null, etapa);
        return alvo == null ? null : new Resgate(identidade, alvo, etapa);
    }

    private record Resgate(Identidade identidade, Alvo alvo, Etapa etapa) {
        boolean corresponde(Resgate atual) {
            return atual != null && identidade.equals(atual.identidade) && etapa == atual.etapa
                    && alvo.corresponde(atual.alvo);
        }
    }

    @Override
    public EstadoEfeito observar(Identidade identidade, Duration prazo) {
        return observar(identidade, prazo, null);
    }

    @Override
    public EstadoEfeito observar(Comando comando) {
        return observar(comando.identidade(), comando.prazo(), comando.posse());
    }

    @Override
    public EstadoEfeito executar(Comando comando) {
        if (comando == null || operacoes.consultarModalidade(comando.identidade())
                .filter(modo -> !modo.bloqueiaDespacho(comando.identidade().etapa())).isEmpty()) {
            return EstadoEfeito.INDETERMINADO;
        }
        if (comando != null && comando.identidade().etapa() == Etapa.PROVISIONAR_ADMIN && administrador != null) {
            return dentroDoPrazo(comando.prazo(), expira -> {
                var alvo = leituraCentral.execute(status -> carregarAlvo(comando.identidade(), comando.posse()));
                return alvo == null ? EstadoEfeito.INDETERMINADO
                        : processarAdministrador(comando.identidade(), comando.posse(), alvo, expira, true);
            });
        }
        if (comando != null && comando.identidade().etapa() == Etapa.ENVIAR_CONVITE && fluxoConvite != null) {
            return dentroDoPrazo(comando.prazo(), expira -> {
                var alvo = leituraCentral.execute(status -> carregarAlvo(comando.identidade(), comando.posse()));
                return alvo == null ? EstadoEfeito.INDETERMINADO
                        : processarEnvio(comando.identidade(), comando.posse(), alvo, expira, true);
            });
        }
        if (comando != null && comando.identidade().etapa() == Etapa.REGISTRAR_CONVITE && registroConvite != null) {
            return dentroDoPrazo(comando.prazo(), expira -> {
                var alvo = leituraCentral.execute(status -> carregarAlvo(comando.identidade(), comando.posse()));
                return alvo == null ? EstadoEfeito.INDETERMINADO
                        : processarConvite(comando.identidade(), comando.posse(), alvo, expira, true);
            });
        }
        if (comando != null && comando.identidade().etapa() == Etapa.PREPARAR_CREDENCIAIS && credenciais != null) {
            return dentroDoPrazo(comando.prazo(), expira -> solicitarPreparacao(comando, expira));
        }
        if (comando != null && comando.identidade().etapa() == Etapa.APLICAR_MIGRATIONS && migrador != null) {
            return dentroDoPrazo(comando.prazo(), expira -> aplicarMigrations(comando, expira));
        }
        if (criador == null || comando == null || comando.identidade().etapa() != Etapa.CRIAR_BANCO) {
            return EstadoEfeito.INDETERMINADO;
        }
        return dentroDoPrazo(comando.prazo(), expira -> criarBanco(comando, expira));
    }

    private EstadoEfeito aplicarMigrations(Comando comando, long expira) {
        var identidade = comando.identidade();
        var alvo = leituraCentral.execute(status -> carregarAlvo(identidade, comando.posse()));
        var prova = registro.consultar(identidade).orElse(null);
        if (alvo == null || prova == null || prazoEncerrado(expira)
                || operacoes.consultarIntencaoEfeito(identidade).isPresent()
                || observarCredenciais(identidade, alvo, prova, expira) != EstadoEfeito.CONCLUIDO_CONFIRMADO) {
            return EstadoEfeito.INDETERMINADO;
        }
        BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                && registro.consultar(identidade).filter(prova::equals).isPresent()
                && alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, comando.posse())))
                && !prazoEncerrado(expira);
        var resultado = migrador.avaliar(alvo.destino(), prova, expira, vigente, () -> vigente.getAsBoolean()
                && sonda.observar(alvo.destino(), prova, expira) == EstadoEfeito.CONCLUIDO_CONFIRMADO
                && vigente.getAsBoolean()
                && operacoes.registrarIntencaoEfeito(identidade, comando.posse(), alvo.revisao(),
                        prova.servidorId(), prova.servidorUuid(), prova.banco())
                && vigente.getAsBoolean());
        return resultado == EstadoEfeito.CONCLUIDO_CONFIRMADO && vigente.getAsBoolean()
                && operacoes.registrarObservacaoDestino(identidade, comando.posse(), alvo.geracao(), alvo.revisao(), resultado)
                ? resultado : EstadoEfeito.INDETERMINADO;
    }

    private EstadoEfeito solicitarPreparacao(Comando comando, long expira) {
        var identidade = comando.identidade();
        var alvo = leituraCentral.execute(status -> carregarAlvo(identidade, comando.posse()));
        var prova = registro.consultar(identidade).orElse(null);
        if (alvo != null && prova != null && !prazoEncerrado(expira)
                && observarCredenciais(identidade, alvo, prova, expira) == EstadoEfeito.AUSENTE_CONFIRMADO
                && registro.consultar(identidade).filter(prova::equals).isPresent()
                && alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, comando.posse())))
                && !prazoEncerrado(expira)) {
            operacoes.registrarIntencaoEfeito(identidade, comando.posse(), alvo.revisao(),
                    prova.servidorId(), prova.servidorUuid(), prova.banco());
        }
        // O operador publica a prova e os segredos; a retomada é autorizada.
        return EstadoEfeito.INDETERMINADO;
    }

    private EstadoEfeito observarCredenciais(Identidade identidade, Alvo alvo,
            RegistroObservacaoProvisionamento.Evidencia prova, long expira) {
        var criacao = identidadeEm(identidade, Etapa.CRIAR_BANCO);
        if (prova.comprovacao() != RegistroObservacaoProvisionamento.Comprovacao.CRIACAO_CONFIRMADA
                || operacoes.consultarIntencaoEfeito(criacao).filter(evento -> evento.corresponde(criacao,
                        prova.servidorId(), prova.servidorUuid(), prova.banco(), prova.chaveIntencao(),
                        prova.geracaoDespacho(), prova.atestadoEm())).isEmpty()
                || sonda.observar(alvo.destino(), prova, expira) != EstadoEfeito.CONCLUIDO_CONFIRMADO) {
            return EstadoEfeito.INDETERMINADO;
        }
        var preparacao = identidadeEm(identidade, Etapa.PREPARAR_CREDENCIAIS);
        var intencao = operacoes.consultarIntencaoEfeito(preparacao);
        var contas = prova.contas();
        if (contas == null) {
            return intencao.isEmpty() && identidade.etapa() == Etapa.PREPARAR_CREDENCIAIS
                    ? EstadoEfeito.AUSENTE_CONFIRMADO : EstadoEfeito.INDETERMINADO;
        }
        return !contas.atestado().isBefore(prova.atestadoEm()) && !contas.atestado().isAfter(Instant.now())
                && intencao.filter(evento -> evento.corresponde(preparacao, prova.servidorId(), prova.servidorUuid(),
                prova.banco(), contas.chave(), contas.geracao(), contas.atestado())).isPresent()
                && credenciais.confirmar(alvo.destino(), prova, expira, identidade.etapa() == Etapa.VALIDAR_FINAL)
                ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
    }

    static Identidade identidadeEm(Identidade identidade, Etapa etapa) {
        return new Identidade(identidade.operacaoId(), identidade.tenantId(), identidade.localizacaoId(), etapa);
    }

    private EstadoEfeito criarBanco(Comando comando, long expira) {
        Identidade identidade = comando.identidade();
        Posse posse = comando.posse();
        Alvo alvo = leituraCentral.execute(status -> carregarAlvo(identidade, posse));
        var evidencia = registro.consultar(identidade);
        if (alvo == null || prazoEncerrado(expira) || evidencia.isEmpty()
                || evidencia.orElseThrow().comprovacao() != RegistroObservacaoProvisionamento.Comprovacao.INTENCAO
                || operacoes.consultarIntencaoEfeito(identidade).isPresent()) {
            return EstadoEfeito.INDETERMINADO;
        }
        var intencao = evidencia.orElseThrow();
        EstadoEfeito observado = sonda.observar(alvo.destino(), intencao, expira);
        if (prazoEncerrado(expira) || !evidencia.equals(registro.consultar(identidade))
                || !operacoes.registrarObservacaoDestino(
                        identidade, posse, alvo.geracao(), alvo.revisao(), observado)) {
            return EstadoEfeito.INDETERMINADO;
        }
        if (observado != EstadoEfeito.AUSENTE_CONFIRMADO) {
            return observado;
        }
        var criacao = criador.criar(alvo.destino(), intencao, expira, () ->
                !prazoEncerrado(expira) && evidencia.equals(registro.consultar(identidade))
                        && alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, posse)))
                        && operacoes.registrarIntencaoEfeito(identidade, posse, alvo.revisao(), intencao.servidorId(),
                                intencao.servidorUuid(), intencao.banco())
                        && !prazoEncerrado(expira));
        if (criacao == CriadorBancoEmpresarialMySql.ResultadoCriacao.CONFLITO) {
            return EstadoEfeito.CONFLITO_DE_PROPRIEDADE;
        }
        if (criacao != CriadorBancoEmpresarialMySql.ResultadoCriacao.DDL_CONFIRMADO) {
            return EstadoEfeito.INDETERMINADO;
        }
        // O retorno normal do DDL ainda exige confirmação independente.
        return observarDestino(identidade, posse, expira);
    }

    private EstadoEfeito observar(Identidade identidade, Duration prazo, Posse posse) {
        if (identidade == null) {
            return EstadoEfeito.INDETERMINADO;
        }
        return dentroDoPrazo(prazo, expira -> observarDestino(identidade, posse, expira));
    }

    private EstadoEfeito dentroDoPrazo(Duration prazo, LongFunction<EstadoEfeito> operacao) {
        if (prazo == null || prazo.isZero() || prazo.isNegative()
                || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive() || !vagas.tryAcquire()) {
            return EstadoEfeito.INDETERMINADO;
        }

        Duration limite = prazo.compareTo(prazoMaximo) < 0 ? prazo : prazoMaximo;
        long expira = System.nanoTime() + limite.toNanos();
        var trabalho = IdentidadesPlataforma.capturarFinalidade(() -> operacao.apply(expira));
        var tarefa = new FutureTask<>(trabalho::get);
        try {
            Thread worker = new Thread(null, () -> {
                try {
                    tarefa.run();
                } finally {
                    vagas.release();
                }
            }, "dpt-observacao-destino", 0, false);
            worker.setDaemon(true);
            worker.start();
        } catch (RuntimeException falha) {
            vagas.release();
            return EstadoEfeito.INDETERMINADO;
        } catch (Error falha) {
            vagas.release();
            throw falha;
        }

        try {
            EstadoEfeito resultado = tarefa.get(Math.max(0, expira - System.nanoTime()), TimeUnit.NANOSECONDS);
            return prazoEncerrado(expira) ? EstadoEfeito.INDETERMINADO : resultado;
        } catch (InterruptedException falha) {
            tarefa.cancel(true);
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException falha) {
            tarefa.cancel(true);
        }
        return EstadoEfeito.INDETERMINADO;
    }

    private EstadoEfeito observarDestino(Identidade identidade, Posse posse, long expira) {
        var modalidade = operacoes.consultarModalidade(identidade).orElse(null);
        if (modalidade == null) {
            return EstadoEfeito.INDETERMINADO;
        }
        boolean adocaoInicial = modalidade == OperacaoProvisionamentoTenantPlataformaRepository.Modalidade.ADOCAO
                && identidade.etapa() == Etapa.CRIAR_BANCO;
        boolean adocaoLeitura = modalidade == OperacaoProvisionamentoTenantPlataformaRepository.Modalidade.ADOCAO
                && (identidade.etapa() == Etapa.PREPARAR_CREDENCIAIS || identidade.etapa() == Etapa.APLICAR_MIGRATIONS
                        || identidade.etapa() == Etapa.PREPARAR_DADOS || identidade.etapa() == Etapa.VALIDAR_PRE_CONVITE);
        if (modalidade.bloqueiaDespacho(identidade.etapa()) && !adocaoInicial && !adocaoLeitura) {
            return EstadoEfeito.INDETERMINADO;
        }
        Alvo alvo = leituraCentral.execute(status -> carregarAlvo(identidade, posse));
        if (alvo == null || prazoEncerrado(expira)) {
            return EstadoEfeito.INDETERMINADO;
        }

        EstadoEfeito resultado = EstadoEfeito.INDETERMINADO;
        if (adocaoInicial) {
            resultado = observarAdocao(identidade, posse, alvo, expira);
        } else if (adocaoLeitura) {
            resultado = observarLeituraAdocao(identidade, posse, alvo, expira);
        } else if (identidade.etapa() == Etapa.CRIAR_BANCO) {
            try {
                var evidencia = registro.consultar(identidade);
                if (evidencia.isPresent()) {
                    var prova = evidencia.orElseThrow();
                    if (prova.comprovacao() == RegistroObservacaoProvisionamento.Comprovacao.ADOCAO_CONFIRMADA) {
                        return EstadoEfeito.INDETERMINADO;
                    }
                    var intencao = operacoes.consultarIntencaoEfeito(identidade);
                    boolean vinculada = prova.comprovacao() == RegistroObservacaoProvisionamento.Comprovacao.INTENCAO
                            ? intencao.isEmpty()
                            : intencao.filter(evento -> evento.corresponde(identidade, prova.servidorId(),
                                    prova.servidorUuid(), prova.banco(), prova.chaveIntencao(),
                                    prova.geracaoDespacho(), prova.atestadoEm())).isPresent();
                    if (vinculada && !prazoEncerrado(expira)) {
                        resultado = sonda.observar(alvo.destino(), prova, expira);
                        if (!evidencia.equals(registro.consultar(identidade))) {
                            resultado = EstadoEfeito.INDETERMINADO;
                        }
                    }
                }
            } catch (RuntimeException falha) {
                resultado = EstadoEfeito.INDETERMINADO;
            }
        }

        if (!adocaoLeitura && identidade.etapa() == Etapa.PREPARAR_CREDENCIAIS && credenciais != null) {
            var prova = registro.consultar(identidade);
            if (prova.isPresent()) {
                resultado = observarCredenciais(identidade, alvo, prova.orElseThrow(), expira);
                if (!prova.equals(registro.consultar(identidade))) {
                    resultado = EstadoEfeito.INDETERMINADO;
                }
            }
        }
        if (!adocaoLeitura && identidade.etapa() == Etapa.APLICAR_MIGRATIONS && migrador != null) {
            var prova = registro.consultar(identidade).orElse(null);
            if (prova != null && observarCredenciais(identidade, alvo, prova, expira) == EstadoEfeito.CONCLUIDO_CONFIRMADO) {
                resultado = migrador.avaliar(alvo.destino(), prova, expira, () -> !prazoEncerrado(expira)
                        && registro.consultar(identidade).filter(prova::equals).isPresent()
                        && alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, posse))), null);
                if (resultado == EstadoEfeito.AUSENTE_CONFIRMADO
                        && operacoes.consultarIntencaoEfeito(identidade).isPresent()) {
                    resultado = EstadoEfeito.INDETERMINADO;
                }
            }
        }
        if (!adocaoLeitura
                && (identidade.etapa() == Etapa.PREPARAR_DADOS || identidade.etapa() == Etapa.VALIDAR_PRE_CONVITE)
                && credenciais != null) {
            resultado = conferirDadosEProntidao(identidade, posse, alvo, expira);
        }
        if (identidade.etapa() == Etapa.ENVIAR_CONVITE && fluxoConvite != null) {
            resultado = processarEnvio(identidade, posse, alvo, expira, false);
        }
        if (identidade.etapa() == Etapa.REGISTRAR_CONVITE && registroConvite != null) {
            resultado = processarConvite(identidade, posse, alvo, expira, false);
        }
        if (identidade.etapa() == Etapa.PROVISIONAR_ADMIN && administrador != null) {
            resultado = processarAdministrador(identidade, posse, alvo, expira, false);
        }
        if (identidade.etapa() == Etapa.VALIDAR_FINAL && fluxoConvite != null) {
            var identidadeProva = identidadeProvaOnboarding(identidade, modalidade);
            var prova = registro.consultar(identidadeProva).orElse(null);
            resultado = prova == null ? EstadoEfeito.INDETERMINADO
                    : observarProntidaoFinal(identidade, posse, alvo, prova, expira, identidadeProva);
        }
        if (prazoEncerrado(expira)) {
            return EstadoEfeito.INDETERMINADO;
        }
        return operacoes.registrarObservacaoDestino(identidade, posse, alvo.geracao(), alvo.revisao(), resultado)
                ? resultado : EstadoEfeito.INDETERMINADO;
    }

    private EstadoEfeito observarAdocao(Identidade identidade, Posse posse, Alvo alvo, long expira) {
        var destino = alvo.destino();
        String host = destino.hostname().valor();
        if (prazoEncerrado(expira) || !("localhost".equals(host) || "127.0.0.1".equals(host))) {
            return EstadoEfeito.INDETERMINADO;
        }
        String banco = destino.nomeBanco().valor();
        var intencao = posse == null ? operacoes.consultarIntencaoEfeito(identidade)
                : operacoes.reservarDespachoAdocao(identidade, posse, alvo.revisao(), destino.servidorBancoId(),
                        ObservadorAdocaoBancoTenant.INSTANCIA, banco);
        if (intencao.isEmpty()) {
            return EstadoEfeito.INDETERMINADO;
        }
        var prova = registro.consultar(identidade).orElse(null);
        return prova != null && !destino.referenciaSegredo().equals(prova.referenciaObservador())
                && new ObservadorAdocaoBancoTenant().correspondeAoDespacho(prova, identidade, intencao.orElseThrow(),
                        "127.0.0.1", destino.porta(), destino.servidorBancoId(), banco, Instant.now())
                && !prazoEncerrado(expira) && registro.consultar(identidade).filter(prova::equals).isPresent()
                ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
    }

    /**
     * A validação externa ocorre sem manter locks centrais. O chamador revalida a revisão
     * do catálogo sob lock e a vigência da prova antes de confirmar o checkpoint.
     */
    public java.util.Optional<BooleanSupplier> verificarCheckpointAdocaoDev(
            OperacaoProvisionamentoTenantPlataformaRepository.CheckpointAdocaoDev checkpoint) {
        if (checkpoint == null || !(registro instanceof RegistroObservacaoProvisionamento.ProvaAdocao memoria)) {
            return java.util.Optional.empty();
        }
        var id = checkpoint.identidade();
        var inicial = identidadeEm(id, Etapa.CRIAR_BANCO);
        if (!"localhost".equals(checkpoint.host()) || checkpoint.porta() != 63268) {
            return java.util.Optional.empty();
        }
        var destino = new MetadadosConexaoTenant(id.tenantId(), id.localizacaoId(), 1L, checkpoint.host(),
                checkpoint.porta(), checkpoint.banco(), checkpoint.referencia(), checkpoint.versao());
        var prova = memoria.consultar(inicial).orElse(null);
        if (prova == null || destino.referenciaSegredo().equals(prova.referenciaObservador())
                || !new ObservadorAdocaoBancoTenant().correspondeAoDespacho(prova, inicial,
                        checkpoint.despacho(), "127.0.0.1", destino.porta(), destino.servidorBancoId(),
                        destino.nomeBanco().valor(), Instant.now())) {
            return java.util.Optional.empty();
        }
        long expira = System.nanoTime() + prazoMaximo.toNanos();
        BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                && memoria.consultar(inicial).filter(prova::equals).isPresent();
        boolean confirmada = switch (id.etapa()) {
            case CRIAR_BANCO -> vigente.getAsBoolean();
            case PREPARAR_CREDENCIAIS -> credenciais != null
                    && credenciais.consultarRuntimeAdocao(destino, prova, expira, vigente, fonte -> {
                        try (var conexao = fonte.getConnection()) {
                            return !conexao.isClosed();
                        }
                    });
            case APLICAR_MIGRATIONS -> credenciais != null && validadorSchema != null
                    && memoria.digestFlyway(inicial, prova).filter(digest -> credenciais.consultarRuntimeAdocao(
                            destino, prova, expira, vigente, fonte -> digest.equals(
                                    validadorSchema.observarHistoricoValidado(fonte, destino.nomeBanco().valor(),
                                            destino.versaoSchemaEsperada())))).isPresent();
            default -> false;
        };
        return confirmada && vigente.getAsBoolean() ? java.util.Optional.of(vigente) : java.util.Optional.empty();
    }

    static boolean conferirHistoricoEDadosAdocao(Etapa etapa, String digestEsperado, String digestObservado,
            javax.sql.DataSource fonte, CredenciaisProvisionamentoMySql.ConsultaRuntime dadosIniciais) throws SQLException {
        if (!digestEsperado.equals(digestObservado)) {
            return false;
        }
        return switch (etapa) {
            case APLICAR_MIGRATIONS -> true;
            case PREPARAR_DADOS, VALIDAR_PRE_CONVITE, REGISTRAR_CONVITE, ENVIAR_CONVITE, PROVISIONAR_ADMIN, VALIDAR_FINAL
                    -> dadosIniciais.executar(fonte);
            default -> false;
        };
    }

    private EstadoEfeito observarLeituraAdocao(Identidade identidade, Posse posse, Alvo alvo, long expira) {
        var inicial = identidadeEm(identidade, Etapa.CRIAR_BANCO);
        var prova = registro.consultar(inicial).orElse(null);
        return conferirLeituraAdocao(identidade, posse, alvo, expira, prova);
    }

    private EstadoEfeito conferirLeituraAdocao(Identidade identidade, Posse posse, Alvo alvo, long expira,
            RegistroObservacaoProvisionamento.Evidencia prova) {
        return conferirLeituraAdocao(identidade, alvo, expira, prova,
                () -> alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, posse))));
    }

    private EstadoEfeito conferirLeituraAdocao(Identidade identidade, Alvo alvo, long expira,
            RegistroObservacaoProvisionamento.Evidencia prova, BooleanSupplier alvoVigente) {
        if (!(registro instanceof RegistroObservacaoProvisionamento.ProvaAdocao memoria)
                || credenciais == null || validadorSchema == null || prazoEncerrado(expira)) {
            return EstadoEfeito.INDETERMINADO;
        }
        var inicial = identidadeEm(identidade, Etapa.CRIAR_BANCO);
        var despacho = operacoes.consultarIntencaoEfeito(inicial).orElse(null);

        var destino = alvo.destino();
        String host = destino.hostname().valor();
        if (prova == null || !("localhost".equals(host) || "127.0.0.1".equals(host))
                || !new ObservadorAdocaoBancoTenant().correspondeAoDespacho(prova, inicial, despacho, "127.0.0.1",
                        destino.porta(), destino.servidorBancoId(), destino.nomeBanco().valor(), Instant.now())) {
            return EstadoEfeito.INDETERMINADO;
        }
        String digest = memoria.digestFlyway(inicial, prova).orElse(null);
        if (digest == null) {
            return EstadoEfeito.INDETERMINADO;
        }
        BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                && memoria.consultar(inicial).filter(prova::equals).isPresent()
                && alvoVigente.getAsBoolean();
        var destinoLeitura = new MetadadosConexaoTenant(destino.tenantId(), destino.localizacaoId(),
                destino.servidorBancoId(), "localhost", destino.porta(), destino.nomeBanco().valor(),
                destino.referenciaSegredo(), destino.versaoSchemaEsperada());
        CredenciaisProvisionamentoMySql.ConsultaRuntime consulta = fonte -> {
            if (identidade.etapa() == Etapa.PREPARAR_CREDENCIAIS) {
                try (var conexao = fonte.getConnection()) {
                    return !conexao.isClosed();
                }
            }
            return conferirHistoricoEDadosAdocao(identidade.etapa(), digest,
                    validadorSchema.observarHistoricoValidado(fonte,
                            destino.nomeBanco().valor(), destino.versaoSchemaEsperada()),
                    fonte, dados -> DadosIniciaisProvisionamentoMySql.conferir(dados, expira));
        };
        boolean confirmada = identidade.etapa() == Etapa.VALIDAR_FINAL
                ? credenciais.consultarRuntimeFinalAdocao(destinoLeitura, prova, expira, vigente, consulta)
                : credenciais.consultarRuntimeAdocao(destinoLeitura, prova, expira, vigente,
                        identidade.etapa() == Etapa.REGISTRAR_CONVITE || identidade.etapa() == Etapa.ENVIAR_CONVITE
                                || identidade.etapa() == Etapa.PROVISIONAR_ADMIN, consulta);
        return confirmada ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
    }

    private EstadoEfeito processarAdministrador(Identidade identidade, Posse posse, Alvo alvo,
            long expira, boolean criar) {
        var modalidade = operacoes.consultarModalidade(identidade).orElse(null);
        if (modalidade == null) {
            return EstadoEfeito.INDETERMINADO;
        }
        boolean adocao = modalidade == OperacaoProvisionamentoTenantPlataformaRepository.Modalidade.ADOCAO;
        var identidadeProva = identidadeProvaOnboarding(identidade, modalidade);
        var prova = registro.consultar(identidadeProva).orElse(null);
        if (prova == null || fluxoConvite == null) {
            return EstadoEfeito.INDETERMINADO;
        }
        BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                && registro.consultar(identidadeProva).filter(prova::equals).isPresent()
                && alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, posse)))
                && !prazoEncerrado(expira);
        if (adocao
                ? conferirLeituraAdocao(identidade, alvo, expira, prova, vigente) != EstadoEfeito.CONCLUIDO_CONFIRMADO
                        || !conferirAceitePersistido(identidade, alvo, prova, expira, vigente)
                : !conferirAceiteParaAdministracao(identidade, alvo, prova, expira, vigente)) {
            return EstadoEfeito.INDETERMINADO;
        }
        var registroId = identidadeEm(identidade, Etapa.REGISTRAR_CONVITE);
        var intencaoConvite = operacoes.consultarIntencaoEfeito(registroId).filter(evento ->
                evento.vinculada(registroId, prova.servidorId(), prova.servidorUuid(), prova.banco()));
        var intencaoAdmin = operacoes.consultarIntencaoEfeito(identidade).orElse(null);
        if (intencaoConvite.isEmpty()) {
            return EstadoEfeito.INDETERMINADO;
        }
        if (intencaoAdmin != null && !intencaoAdmin.vinculada(identidade,
                prova.servidorId(), prova.servidorUuid(), prova.banco())) {
            return EstadoEfeito.CONFLITO_DE_PROPRIEDADE;
        }
        var resultado = administrador.processar(identidade, alvo.destino(), prova, alvo.convite(),
                intencaoConvite.orElseThrow(), intencaoAdmin, expira, vigente, criar && intencaoAdmin == null ? () -> {
                    if (!vigente.getAsBoolean()
                            || (adocao ? conferirLeituraAdocao(identidade, alvo, expira, prova, vigente)
                                    : sonda.observar(alvo.destino(), prova, expira))
                                    != EstadoEfeito.CONCLUIDO_CONFIRMADO
                            || !vigente.getAsBoolean()
                            || !operacoes.registrarIntencaoEfeito(identidade, posse, alvo.revisao(),
                                    prova.servidorId(), prova.servidorUuid(), prova.banco())) {
                        return null;
                    }
                    return operacoes.consultarIntencaoEfeito(identidade).filter(evento ->
                            evento.geracao() == posse.geracao() && evento.vinculada(identidade,
                                    prova.servidorId(), prova.servidorUuid(), prova.banco())).orElse(null);
                } : null);
        if (criar && !operacoes.registrarObservacaoDestino(
                identidade, posse, alvo.geracao(), alvo.revisao(), resultado)) {
            return EstadoEfeito.INDETERMINADO;
        }
        return resultado;
    }

    @Override
    public boolean confirmar(Candidata candidata) {
        if (candidata == null || administrador == null || fluxoConvite == null || credenciais == null) {
            return false;
        }
        return dentroDoPrazo(prazoMaximo, expira -> {
            var identidade = new Identidade(candidata.operacao(), candidata.tenant(),
                    candidata.localizacao(), Etapa.VALIDAR_FINAL);
            java.util.function.Supplier<Alvo> ler = () -> leituraCentral.execute(
                    status -> carregarAlvo(identidade, null, null, false, true));
            Alvo alvo = ler.get();
            if (alvo == null || !correspondeCandidata(candidata, alvo.destino(), alvo.geracao(), alvo.revisao())) {
                return EstadoEfeito.INDETERMINADO;
            }
            var modalidade = operacoes.consultarModalidade(identidade).orElse(null);
            if (modalidade == null) {
                return EstadoEfeito.INDETERMINADO;
            }
            var identidadeProva = identidadeProvaOnboarding(identidade, modalidade);
            var prova = registro.consultar(identidadeProva).orElse(null);
            if (prova == null) {
                return EstadoEfeito.INDETERMINADO;
            }
            BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                    && registro.consultar(identidadeProva).filter(prova::equals).isPresent()
                    && alvo.corresponde(ler.get()) && !prazoEncerrado(expira);
            boolean adocao = modalidade == OperacaoProvisionamentoTenantPlataformaRepository.Modalidade.ADOCAO;
            if (!vigente.getAsBoolean()
                    || observarProntidaoFinal(identidade, alvo, prova, expira, vigente, adocao)
                            != EstadoEfeito.CONCLUIDO_CONFIRMADO
                    || !vigente.getAsBoolean()) {
                return EstadoEfeito.INDETERMINADO;
            }
            return administrador.abrirGeracaoInicial(identidade, alvo.destino(), prova, expira, vigente)
                    ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
        }) == EstadoEfeito.CONCLUIDO_CONFIRMADO;
    }

    static boolean correspondeCandidata(Candidata candidata, MetadadosConexaoTenant destino,
            long geracao, LocalDateTime revisao) {
        return candidata.tenant() == destino.tenantId() && candidata.localizacao() == destino.localizacaoId()
                && candidata.geracao() == geracao && revisao != null && revisao.equals(candidata.revisaoOperacao());
    }

    boolean prepararControleLegado(CheckpointRevogacaoSessoesTenant.Pendencia alvo,
            long expira, BooleanSupplier vigente) {
        if (administrador == null || !vigente.getAsBoolean()) {
            return false;
        }
        var identidade = new Identidade(alvo.operacao(), alvo.destino().tenantId(), alvo.destino().localizacaoId(),
                Etapa.CRIAR_BANCO);
        var prova = registro.consultar(identidade).orElse(null);
        if (prova == null || prova.contas() == null
                || prova.comprovacao() != RegistroObservacaoProvisionamento.Comprovacao.CRIACAO_CONFIRMADA
                || operacoes.consultarIntencaoEfeito(identidade).filter(evento -> evento.corresponde(
                        identidade, prova.servidorId(), prova.servidorUuid(), prova.banco(), prova.chaveIntencao(),
                        prova.geracaoDespacho(), prova.atestadoEm())).isEmpty()
                || sonda.observar(alvo.destino(), prova, expira) != EstadoEfeito.CONCLUIDO_CONFIRMADO) {
            return false;
        }
        return administrador.prepararControleLegadoFechado(identidade, alvo.destino(), prova, expira,
                () -> vigente.getAsBoolean() && registro.consultar(identidade).filter(prova::equals).isPresent());
    }

    boolean confirmarProntidaoDaReativacao(CheckpointRevogacaoSessoesTenant.Pendencia alvo,
            long expira, BooleanSupplier vigente) {
        if (administrador == null || fluxoConvite == null || credenciais == null || !vigente.getAsBoolean()) {
            return false;
        }
        var identidade = new Identidade(alvo.operacao(), alvo.destino().tenantId(), alvo.destino().localizacaoId(),
                Etapa.VALIDAR_FINAL);
        var detalhes = leituraCentral.execute(status -> carregarAlvo(identidade, null, null, true, true));
        var prova = registro.consultar(identidade).orElse(null);
        return detalhes != null && prova != null && "CONCLUIDA".equals(detalhes.estado())
                && observarProntidaoFinal(identidade, detalhes, prova, expira,
                        () -> vigente.getAsBoolean() && registro.consultar(identidade).filter(prova::equals).isPresent())
                        == EstadoEfeito.CONCLUIDO_CONFIRMADO;
    }

    private EstadoEfeito observarProntidaoFinal(Identidade identidade, Posse posse, Alvo alvo,
            RegistroObservacaoProvisionamento.Evidencia prova, long expira, Identidade identidadeProva) {
        return observarProntidaoFinal(identidade, alvo, prova, expira, () -> !prazoEncerrado(expira)
                && registro.consultar(identidadeProva).filter(prova::equals).isPresent()
                && alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, posse)))
                && !prazoEncerrado(expira), !identidade.equals(identidadeProva));
    }

    private EstadoEfeito observarProntidaoFinal(Identidade identidade, Alvo alvo,
            RegistroObservacaoProvisionamento.Evidencia prova, long expira, BooleanSupplier vigente) {
        return observarProntidaoFinal(identidade, alvo, prova, expira, vigente, false);
    }

    private EstadoEfeito observarProntidaoFinal(Identidade identidade, Alvo alvo,
            RegistroObservacaoProvisionamento.Evidencia prova, long expira, BooleanSupplier vigente, boolean adocao) {
        if (administrador == null || (adocao
                ? conferirLeituraAdocao(identidade, alvo, expira, prova, vigente) != EstadoEfeito.CONCLUIDO_CONFIRMADO
                        || !conferirAceitePersistido(identidade, alvo, prova, expira, vigente)
                : !conferirAceiteParaAdministracao(identidade, alvo, prova, expira, vigente))) {
            return EstadoEfeito.INDETERMINADO;
        }
        var etapas = leituraCentral.execute(status -> entityManager.createNativeQuery("""
                SELECT COUNT(DISTINCT etapa_anterior)
                FROM tenant_provisionamento_evento
                WHERE operacao_id = :operacao AND tipo_evento = 'ETAPA_AVANCADA' AND resultado = 'CONFIRMADO'
                  AND etapa_anterior IN ('CRIAR_BANCO', 'PREPARAR_CREDENCIAIS', 'APLICAR_MIGRATIONS',
                    'PREPARAR_DADOS', 'VALIDAR_PRE_CONVITE', 'REGISTRAR_CONVITE', 'PROVISIONAR_ADMIN')
                """).setParameter("operacao", identidade.operacaoId()).getSingleResult());
        if (!(etapas instanceof Number total) || total.intValue() != 7) {
            return EstadoEfeito.INDETERMINADO;
        }
        var registroId = identidadeEm(identidade, Etapa.REGISTRAR_CONVITE);
        var adminId = identidadeEm(identidade, Etapa.PROVISIONAR_ADMIN);
        var registroConvite = operacoes.consultarIntencaoEfeito(registroId).filter(evento ->
                evento.vinculada(registroId, prova.servidorId(), prova.servidorUuid(), prova.banco()));
        var intencaoAdmin = operacoes.consultarIntencaoEfeito(adminId).filter(evento ->
                evento.vinculada(adminId, prova.servidorId(), prova.servidorUuid(), prova.banco()));
        if (registroConvite.isEmpty() || intencaoAdmin.isEmpty()) {
            return EstadoEfeito.INDETERMINADO;
        }
        var recibo = administrador.comprovar(adminId, alvo.destino(), prova, alvo.convite(),
                registroConvite.orElseThrow(), intencaoAdmin.orElseThrow(), expira, vigente);
        if (recibo == null || !recibo.valido()) {
            return EstadoEfeito.INDETERMINADO;
        }
        CredenciaisProvisionamentoMySql.ConsultaRuntime conferirPerfil = fonte ->
                DadosIniciaisProvisionamentoMySql.conferirPerfilInicial(fonte,
                        recibo.organizacao(), recibo.usuario(), alvo.convite().nomeOrganizacao(),
                        alvo.convite().emailAdministrador(), expira);
        boolean perfilCompativel = adocao
                ? credenciais.consultarRuntimeFinalAdocao(alvo.destino(), prova, expira, vigente, conferirPerfil)
                : credenciais.consultarRuntime(alvo.destino(), prova, expira, vigente, 1, true, conferirPerfil);
        return perfilCompativel && vigente.getAsBoolean()
                && (adocao || sonda.observar(alvo.destino(), prova, expira) == EstadoEfeito.CONCLUIDO_CONFIRMADO)
                && vigente.getAsBoolean() ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
    }

    private boolean conferirAceiteParaAdministracao(Identidade identidade, Alvo alvo,
            RegistroObservacaoProvisionamento.Evidencia prova, long expira, BooleanSupplier vigente) {
        if (alvo.convite() == null || !vigente.getAsBoolean()
                || conferirDadosEProntidao(identidade, alvo, expira, prova, vigente) != EstadoEfeito.CONCLUIDO_CONFIRMADO) {
            return false;
        }
        return conferirAceitePersistido(identidade, alvo, prova, expira, vigente);
    }

    private boolean conferirAceitePersistido(Identidade identidade, Alvo alvo,
            RegistroObservacaoProvisionamento.Evidencia prova, long expira, BooleanSupplier vigente) {
        if (alvo.convite() == null || !vigente.getAsBoolean()) {
            return false;
        }
        var registroId = identidadeEm(identidade, Etapa.REGISTRAR_CONVITE);
        var intencao = operacoes.consultarIntencaoEfeito(registroId)
                .filter(evento -> evento.vinculada(registroId, prova.servidorId(), prova.servidorUuid(), prova.banco()));
        boolean aceiteCentral = Boolean.TRUE.equals(leituraCentral.execute(status -> !entityManager.createNativeQuery("""
                SELECT id FROM tenant_provisionamento_evento
                WHERE operacao_id = :operacao AND tipo_evento = 'ACEITE_CONFIRMADO'
                  AND etapa_posterior = 'PROVISIONAR_ADMIN' AND resultado = 'CONFIRMADO'
                """).setParameter("operacao", identidade.operacaoId()).setMaxResults(1).getResultList().isEmpty()));
        return aceiteCentral && intencao.isPresent() && fluxoConvite.confirmarAceitePersistido(
                identidade, alvo.destino(), prova, alvo.convite(), intencao.orElseThrow(), expira, vigente);
    }

    private EstadoEfeito processarEnvio(Identidade identidade, Posse posse, Alvo alvo,
            long expira, boolean despachar) {
        var modalidade = operacoes.consultarModalidade(identidade).orElse(null);
        if (modalidade == null) {
            return EstadoEfeito.INDETERMINADO;
        }
        boolean adocao = modalidade == OperacaoProvisionamentoTenantPlataformaRepository.Modalidade.ADOCAO;
        var identidadeProva = identidadeProvaOnboarding(identidade, modalidade);
        var prova = registro.consultar(identidadeProva).orElse(null);
        if (prova == null || alvo.convite() == null || prazoEncerrado(expira)
                || (adocao ? conferirLeituraAdocao(identidade, posse, alvo, expira, prova)
                        : conferirDadosEProntidao(identidade, posse, alvo, expira, prova))
                        != EstadoEfeito.CONCLUIDO_CONFIRMADO) {
            return EstadoEfeito.INDETERMINADO;
        }
        var registroId = identidadeEm(identidade, Etapa.REGISTRAR_CONVITE);
        var intencaoRegistro = operacoes.consultarIntencaoEfeito(registroId)
                .filter(evento -> evento.vinculada(registroId, prova.servidorId(), prova.servidorUuid(), prova.banco()));
        if (intencaoRegistro.isEmpty()) {
            return EstadoEfeito.INDETERMINADO;
        }
        var envio = operacoes.consultarIntencaoEfeito(identidade).orElse(null);
        if (envio != null && !envio.vinculada(identidade, prova.servidorId(), prova.servidorUuid(), prova.banco())) {
            return EstadoEfeito.CONFLITO_DE_PROPRIEDADE;
        }
        BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                && registro.consultar(identidadeProva).filter(prova::equals).isPresent()
                && alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, posse)))
                && !prazoEncerrado(expira);
        var resultado = fluxoConvite.enviar(identidade, alvo.destino(), prova, alvo.convite(), alvo.subdominio(),
                intencaoRegistro.orElseThrow(), envio, expira, vigente, podeAutorizarEnvio(despachar, envio) ? () -> {
                    if (!vigente.getAsBoolean()
                            || (adocao ? conferirLeituraAdocao(identidade, posse, alvo, expira, prova)
                                    : sonda.observar(alvo.destino(), prova, expira))
                                    != EstadoEfeito.CONCLUIDO_CONFIRMADO
                            || !vigente.getAsBoolean()
                            || !operacoes.registrarIntencaoEfeito(identidade, posse, alvo.revisao(),
                                    prova.servidorId(), prova.servidorUuid(), prova.banco())) {
                        return null;
                    }
                    return operacoes.consultarIntencaoEfeito(identidade).filter(evento ->
                            evento.geracao() == posse.geracao() && evento.vinculada(identidade,
                                    prova.servidorId(), prova.servidorUuid(), prova.banco())).orElse(null);
                } : null);
        if (despachar && !operacoes.registrarObservacaoDestino(
                identidade, posse, alvo.geracao(), alvo.revisao(), resultado)) {
            return EstadoEfeito.INDETERMINADO;
        }
        return resultado;
    }

    static boolean podeAutorizarEnvio(boolean despachar,
            OperacaoProvisionamentoTenantPlataformaRepository.IntencaoEfeito envioAnterior) {
        return despachar && envioAnterior == null;
    }

    static Identidade identidadeProvaOnboarding(Identidade identidade,
            OperacaoProvisionamentoTenantPlataformaRepository.Modalidade modalidade) {
        return modalidade == OperacaoProvisionamentoTenantPlataformaRepository.Modalidade.ADOCAO
                ? identidadeEm(identidade, Etapa.CRIAR_BANCO) : identidade;
    }

    private EstadoEfeito processarConvite(Identidade identidade, Posse posse, Alvo alvo,
            long expira, boolean registrar) {
        var modalidade = operacoes.consultarModalidade(identidade).orElse(null);
        if (modalidade == null) {
            return EstadoEfeito.INDETERMINADO;
        }
        boolean adocao = modalidade == OperacaoProvisionamentoTenantPlataformaRepository.Modalidade.ADOCAO;
        var identidadeProva = identidadeProvaOnboarding(identidade, modalidade);
        var prova = registro.consultar(identidadeProva).orElse(null);
        if (prova == null || alvo.convite() == null || prazoEncerrado(expira)
                || (adocao ? conferirLeituraAdocao(identidade, posse, alvo, expira, prova)
                        : conferirDadosEProntidao(identidade, posse, alvo, expira, prova))
                        != EstadoEfeito.CONCLUIDO_CONFIRMADO) {
            return EstadoEfeito.INDETERMINADO;
        }
        BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                && registro.consultar(identidadeProva).filter(prova::equals).isPresent()
                && alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, posse)))
                && !prazoEncerrado(expira);
        var anterior = operacoes.consultarIntencaoEfeito(identidade);
        if (anterior.isPresent() && !anterior.orElseThrow().vinculada(identidade,
                prova.servidorId(), prova.servidorUuid(), prova.banco())) {
            return EstadoEfeito.CONFLITO_DE_PROPRIEDADE;
        }
        var resultado = registroConvite.processar(identidade, alvo.destino(), prova, alvo.convite(),
                anterior.orElse(null), expira, vigente, registrar ? () -> {
                    if (!vigente.getAsBoolean()
                            || (adocao ? conferirLeituraAdocao(identidade, posse, alvo, expira, prova)
                                    : sonda.observar(alvo.destino(), prova, expira))
                                    != EstadoEfeito.CONCLUIDO_CONFIRMADO
                            || !vigente.getAsBoolean()
                            || !operacoes.registrarIntencaoEfeito(identidade, posse, alvo.revisao(),
                                    prova.servidorId(), prova.servidorUuid(), prova.banco())) {
                        return null;
                    }
                    return operacoes.consultarIntencaoEfeito(identidade).filter(intencao ->
                            intencao.geracao() == posse.geracao() && intencao.vinculada(identidade,
                                    prova.servidorId(), prova.servidorUuid(), prova.banco())).orElse(null);
                } : null);
        if (registrar && resultado == EstadoEfeito.CONCLUIDO_CONFIRMADO
                && !operacoes.registrarObservacaoDestino(identidade, posse, alvo.geracao(), alvo.revisao(), resultado)) {
            return EstadoEfeito.INDETERMINADO;
        }
        return resultado;
    }

    private EstadoEfeito conferirDadosEProntidao(Identidade identidade, Posse posse, Alvo alvo, long expira) {
        return conferirDadosEProntidao(identidade, posse, alvo, expira, registro.consultar(identidade).orElse(null));
    }

    private EstadoEfeito conferirDadosEProntidao(Identidade identidade, Posse posse, Alvo alvo,
            long expira, RegistroObservacaoProvisionamento.Evidencia prova) {
        return conferirDadosEProntidao(identidade, alvo, expira, prova, () -> !prazoEncerrado(expira)
                && registro.consultar(identidade).filter(prova::equals).isPresent()
                && alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, posse)))
                && !prazoEncerrado(expira));
    }

    private EstadoEfeito conferirDadosEProntidao(Identidade identidade, Alvo alvo, long expira,
            RegistroObservacaoProvisionamento.Evidencia prova, BooleanSupplier vigente) {
        if (prova == null || !vigente.getAsBoolean()
                || observarCredenciais(identidade, alvo, prova, expira) != EstadoEfeito.CONCLUIDO_CONFIRMADO) {
            return EstadoEfeito.INDETERMINADO;
        }
        boolean preConvite = identidade.etapa() != Etapa.PREPARAR_DADOS;
        boolean preparado = credenciais.consultarRuntime(alvo.destino(), prova, expira,
                vigente, preConvite ? 2 : 1, identidade.etapa() == Etapa.VALIDAR_FINAL, fonte -> {
                    if (preConvite) {
                        validadorSchema.validar(fonte, prova.banco(), alvo.destino().versaoSchemaEsperada());
                    }
                    if (identidade.etapa() == Etapa.REGISTRAR_CONVITE) {
                        try (var conexao = fonte.getConnection()) {
                            if (!CredenciaisProvisionamentoMySql.conferirRuntimeRestrito(conexao, prova.banco(), expira)) {
                                return false;
                            }
                        }
                    }
                    return DadosIniciaisProvisionamentoMySql.conferir(fonte, expira);
                });
        return preparado ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
    }

    @Scheduled(cron = "${app.tenant.provisionamento.fluxo-convite.retencao-cron:-}")
    public synchronized void limparEnvelopesEncerrados() {
        if (fluxoConvite == null || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        final int limite = 16;
        long limiteNanos = System.nanoTime() + prazoMaximo.toNanos();
        var lote = leituraCentral.execute(status -> entityManager.createNativeQuery("""
                SELECT operacao.id, operacao.tenant_id, operacao.localizacao_id, operacao.etapa
                FROM tenant_provisionamento_operacao operacao
                WHERE operacao.id > :cursor AND EXISTS (
                    SELECT 1 FROM tenant_provisionamento_evento evento
                    WHERE evento.operacao_id = operacao.id AND evento.tipo_evento = 'EFEITO_SOLICITADO'
                      AND evento.etapa_posterior = 'REGISTRAR_CONVITE')
                ORDER BY operacao.id
                """).setParameter("cursor", cursorRetencao).setMaxResults(limite).getResultList());
        for (Object item : lote) {
            long restante = limiteNanos - System.nanoTime();
            if (restante <= 0) {
                return;
            }
            Object[] linha = (Object[]) item;
            var identidade = new Identidade(((Number) linha[0]).longValue(), ((Number) linha[1]).longValue(),
                    ((Number) linha[2]).longValue(), Etapa.REGISTRAR_CONVITE);
            var etapa = Etapa.valueOf((String) linha[3]);
            dentroDoPrazo(Duration.ofNanos(restante), expira -> reterEnvelope(identidade, etapa, expira));
            cursorRetencao = identidade.operacaoId();
        }
        if (lote.size() < limite) {
            cursorRetencao = 0;
        }
    }

    private EstadoEfeito reterEnvelope(Identidade identidade, Etapa etapa, long expira) {
        var alvo = leituraCentral.execute(status -> carregarAlvo(identidade, null, etapa, true));
        var prova = registro.consultar(identidade).orElse(null);
        if (alvo == null || prova == null || prazoEncerrado(expira)) {
            return EstadoEfeito.INDETERMINADO;
        }
        var criacao = identidadeEm(identidade, Etapa.CRIAR_BANCO);
        var intencao = operacoes.consultarIntencaoEfeito(identidade).filter(evento ->
                evento.vinculada(identidade, prova.servidorId(), prova.servidorUuid(), prova.banco()));
        if (prova.contas() == null || intencao.isEmpty()
                || operacoes.consultarIntencaoEfeito(criacao).filter(evento -> evento.corresponde(criacao,
                        prova.servidorId(), prova.servidorUuid(), prova.banco(), prova.chaveIntencao(),
                        prova.geracaoDespacho(), prova.atestadoEm())).isEmpty()
                || sonda.observar(alvo.destino(), prova, expira) != EstadoEfeito.CONCLUIDO_CONFIRMADO) {
            return EstadoEfeito.INDETERMINADO;
        }
        BooleanSupplier vigente = () -> !prazoEncerrado(expira)
                && registro.consultar(identidade).filter(prova::equals).isPresent()
                && alvo.corresponde(leituraCentral.execute(status -> carregarAlvo(identidade, null, etapa, true)))
                && !prazoEncerrado(expira);
        boolean cancelada = "CANCELADA".equals(alvo.estado());
        boolean envelope = fluxoConvite.limparEnvelopeTerminal(identidade, alvo.destino(), prova,
                intencao.orElseThrow(), cancelada, expira, vigente);
        boolean credencial = !cancelada || administrador != null && administrador.descartarCredencialCancelada(
                identidade, alvo.destino(), prova, intencao.orElseThrow(), expira, vigente);
        return envelope && credencial ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
    }

    private Alvo carregarAlvo(Identidade identidade, Posse posse) {
        return carregarAlvo(identidade, posse, null, false);
    }

    private Alvo carregarAlvo(Identidade identidade, Posse posse, Etapa etapaResgate) {
        return carregarAlvo(identidade, posse, etapaResgate, false);
    }

    private Alvo carregarAlvo(Identidade identidade, Posse posse, Etapa etapaResgate, boolean retencao) {
        return carregarAlvo(identidade, posse, etapaResgate, retencao, false);
    }

    private Alvo carregarAlvo(Identidade identidade, Posse posse, Etapa etapaResgate, boolean retencao, boolean ativacao) {
        String estado = ativacao ? " AND operacao.estado = 'CONCLUIDA' AND operacao.encerrado_em IS NOT NULL"
                : retencao ? "" : etapaResgate != null ? """
                AND ((operacao.etapa = 'AGUARDAR_ACEITE' AND operacao.estado = 'AGUARDANDO_ACEITE')
                    OR (operacao.etapa = 'PROVISIONAR_ADMIN' AND operacao.estado IN ('PENDENTE', 'EM_EXECUCAO'))
                    OR (operacao.etapa = 'ENVIAR_CONVITE' AND
                        (operacao.estado IN ('PENDENTE', 'EM_EXECUCAO')
                            OR (operacao.estado = 'REQUER_RECONCILIACAO'
                                AND operacao.ultima_falha_codigo = 'EFEITO_INDETERMINADO'))))
                """ : posse == null ? " AND operacao.estado = 'REQUER_RECONCILIACAO'" : """
                 AND operacao.estado = 'EM_EXECUCAO' AND operacao.geracao_execucao = :geracao
                 AND operacao.executor_id = :executor AND operacao.execucao_expira_em > UTC_TIMESTAMP(6)
                 AND operacao.prazo_automatico_em > UTC_TIMESTAMP(6)
                """;
        var consulta = entityManager.createNativeQuery("""
                        SELECT servidor.id, servidor.hostname, servidor.porta, localizacao.nome_banco,
                               localizacao.referencia_segredo, localizacao.versao_schema_esperada,
                               operacao.geracao_execucao, CAST(operacao.atualizado_em AS CHAR),
                               operacao.convite_nome_organizacao, operacao.convite_email_destinatario, tenant.subdominio, operacao.estado
                        FROM tenant_provisionamento_operacao operacao
                        JOIN tenant ON tenant.id = operacao.tenant_id
                        JOIN localizacao_banco_tenant localizacao
                          ON localizacao.tenant_id = operacao.tenant_id AND localizacao.id = operacao.localizacao_id
                        JOIN servidor_banco servidor ON servidor.id = localizacao.servidor_banco_id
                        WHERE operacao.id = :operacao AND operacao.tenant_id = :tenant
                          AND operacao.localizacao_id = :localizacao AND operacao.etapa = :etapa
                          AND ((tenant.estado_ciclo_vida = 'EM_PROVISIONAMENTO' AND tenant.acesso_habilitado = FALSE)
                               OR (:retencao = TRUE AND (tenant.acesso_habilitado = FALSE
                                    OR tenant.localizacao_banco_tenant_id = localizacao.id)))
                          AND (tenant.localizacao_banco_tenant_id IS NULL
                               OR tenant.localizacao_banco_tenant_id = localizacao.id)
                          AND localizacao.estado_localizacao IN ('PREPARANDO', 'PRONTA')
                          AND servidor.estado_servidor = 'ATIVO'
                        """ + estado)
                .setParameter("operacao", identidade.operacaoId())
                .setParameter("tenant", identidade.tenantId())
                .setParameter("localizacao", identidade.localizacaoId())
                .setParameter("etapa", (etapaResgate == null ? identidade.etapa() : etapaResgate).name())
                .setParameter("retencao", retencao);
        if (posse != null) {
            UUID executor = posse.executorId();
            consulta.setParameter("geracao", posse.geracao())
                    .setParameter("executor", ByteBuffer.allocate(16).putLong(executor.getMostSignificantBits())
                            .putLong(executor.getLeastSignificantBits()).array());
        }
        Object[] linha = (Object[]) consulta.getSingleResultOrNull();
        if (linha == null) {
            return null;
        }
        var destino = new MetadadosConexaoTenant(identidade.tenantId(), identidade.localizacaoId(),
                ((Number) linha[0]).longValue(), (String) linha[1], ((Number) linha[2]).intValue(),
                (String) linha[3], (String) linha[4], (String) linha[5]);
        var convite = linha[8] == null || linha[9] == null ? null
                : new ConviteOrganizacaoRecord((String) linha[8], (String) linha[9]);
        return new Alvo(destino, ((Number) linha[6]).longValue(),
                LocalDateTime.parse(((String) linha[7]).replace(' ', 'T')), convite, (String) linha[10], (String) linha[11]);
    }

    private static boolean prazoEncerrado(long expira) {
        return Thread.currentThread().isInterrupted() || expira - System.nanoTime() <= 0;
    }

    private record Alvo(MetadadosConexaoTenant destino, long geracao, LocalDateTime revisao,
            ConviteOrganizacaoRecord convite, String subdominio, String estado) {

        @Override
        public String toString() {
            return "AlvoProvisionamento[conteudo=REDACTED]";
        }

        boolean corresponde(Alvo atual) {
            if (atual == null || geracao != atual.geracao || !revisao.equals(atual.revisao)
                    || !java.util.Objects.equals(convite, atual.convite) || !subdominio.equals(atual.subdominio)
                    || !estado.equals(atual.estado)) {
                return false;
            }
            MetadadosConexaoTenant outro = atual.destino;
            return destino.tenantId().equals(outro.tenantId())
                    && destino.localizacaoId().equals(outro.localizacaoId())
                    && destino.servidorBancoId().equals(outro.servidorBancoId())
                    && destino.hostname().equals(outro.hostname())
                    && destino.porta().equals(outro.porta())
                    && destino.nomeBanco().equals(outro.nomeBanco())
                    && destino.referenciaSegredo().equals(outro.referenciaSegredo())
                    && destino.versaoSchemaEsperada().equals(outro.versaoSchemaEsperada());
        }
    }

    @ConditionalOnProperty(name = "app.tenant.provisionamento.acionamento.habilitado", havingValue = "true")
    @ConditionalOnProperty(name = "app.tenant.provisionamento.adaptador", havingValue = "mysql")
    @Import({ConfiguracaoChaveConviteProtegida.class,
            ConfiguracaoTransporteConviteSmtp.class})
    public static class Configuracao {
        private static final String PREFIXO = "app.tenant.provisionamento.";

        @Bean
        AdaptadorObservacaoProvisionamentoMySql observacaoProvisionamentoMySql(
                FonteCredenciaisTenantGerenciadasPort fonte,
                ResolvedorCredencialBancoTenantPort runtime,
                PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools,
                OperacaoProvisionamentoTenantPlataformaRepository operacoes,
                @Qualifier("plataformaTransactionManager") PlatformTransactionManager plataforma,
                ValidadorSchemaTenant validadorSchema, ContextoOrigemPersistencia origem,
                TokenOpacoService tokens, PasswordEncoder senhas, Validator validador,
                ChaveConviteProvisionamentoPort chaves, ConviteOrganizacaoProperties propriedadesConvite,
                EntregaConviteProvisionamentoPort entrega, Environment ambiente) {
            if (!"arquivo-protegido".equals(ambiente.getProperty(PREFIXO + "observacao.fonte"))
                    || !"smtp".equals(ambiente.getProperty(PREFIXO + "convite.transporte"))) {
                throw new IllegalStateException("Fonte de observação e transporte devem ser selecionados explicitamente.");
            }
            int prazoMillis = ambiente.getRequiredProperty(PREFIXO + "acionamento.efeito-ms", Integer.class);
            int concorrencia = ambiente.getRequiredProperty(PREFIXO + "observacao.concorrencia-maxima", Integer.class);
            int prazoAposAceite = Math.toIntExact(
                    Duration.parse(ambiente.getRequiredProperty(PREFIXO + "prazo-inicial")).toMillis());
            if (prazoMillis <= 0 || concorrencia <= 0 || prazoAposAceite <= 0) {
                throw new IllegalStateException("Prazos e concorrencia do provisionamento devem ser positivos.");
            }

            var resolvers = new java.util.EnumMap<Escopo, ResolvedorCredencialBancoTenantPort>(Escopo.class);
            resolvers.put(Escopo.RUNTIME, runtime);
            var identidades = java.util.Collections.newSetFromMap(
                    new java.util.IdentityHashMap<ResolvedorCredencialBancoTenantPort, Boolean>());
            identidades.add(runtime);
            for (Escopo escopo : java.util.List.of(Escopo.OBSERVACAO, Escopo.CRIACAO, Escopo.MIGRACAO,
                    Escopo.REGISTRO_CONVITE, Escopo.FLUXO_CONVITE, Escopo.ADMINISTRACAO)) {
                var resolvedor = ConfiguracaoCredenciaisTenantGerenciadas.exigirEscopo(fonte, escopo);
                if (!identidades.add(resolvedor)) {
                    throw new IllegalStateException("O provisionamento exige resolvedores segregados por função.");
                }
                resolvers.put(escopo, resolvedor);
            }

            var registro = new RegistroObservacaoProvisionamento.ArquivoProtegido(
                    Path.of(ambiente.getRequiredProperty(PREFIXO + "observacao.registro-diretorio")),
                    ambiente.getRequiredProperty(PREFIXO + "observacao.chave-publica-ed25519"));
            var parametros = pools.parametrosPool();
            String contaCriacao = ambiente.getRequiredProperty(PREFIXO + "criacao.conta");
            var criador = new CriadorBancoEmpresarialMySql(politica, parametros, resolvers.get(Escopo.CRIACAO),
                    ambiente.getRequiredProperty(PREFIXO + "criacao.referencia"), contaCriacao, concorrencia);
            var sonda = new SondaObservacaoProvisionamentoMySql(
                    politica, parametros, resolvers.get(Escopo.OBSERVACAO), concorrencia);
            boolean diario = habilitada(ambiente, "diario.vinculos-habilitados")
                    || habilitada(ambiente, "diario.perfis-habilitados")
                    || habilitada(ambiente, "diario.troca-senha-habilitada")
                    || habilitada(ambiente, "diario.identidades-habilitadas");
            boolean logout = habilitada(ambiente, "logout-recuperacao.habilitada")
                    && habilitada(ambiente, "logout-recuperacao.produtor-habilitado");
            var credenciais = new CredenciaisProvisionamentoMySql(politica, parametros,
                    resolvers.get(Escopo.MIGRACAO), runtime, contaCriacao, concorrencia, diario, logout,
                    habilitada(ambiente, "diario.reset-senha-habilitada"));
            var registroConvite = new RegistroConviteProvisionamentoMySql(politica, parametros,
                    resolvers.get(Escopo.REGISTRO_CONVITE), chaves, propriedadesConvite, tokens,
                    ambiente.getRequiredProperty(PREFIXO + "convite.host-conta"), contaCriacao, concorrencia);
            var fluxoConvite = new FluxoConviteProvisionamentoMySql(politica, parametros,
                    resolvers.get(Escopo.FLUXO_CONVITE), chaves, entrega,
                    ambiente.getRequiredProperty(PREFIXO + "fluxo-convite.host-conta"), contaCriacao, concorrencia);
            var administrador = new AdministradorProvisionamentoMySql(politica, parametros,
                    resolvers.get(Escopo.ADMINISTRACAO), validadorSchema,
                    ambiente.getRequiredProperty(PREFIXO + "admin.host-conta"), contaCriacao, concorrencia);

            return new AdaptadorObservacaoProvisionamentoMySql(registro, sonda::observar, operacoes,
                    plataforma, Duration.ofMillis(prazoMillis), concorrencia, criador, credenciais,
                    validadorSchema, registroConvite, fluxoConvite, origem, tokens, prazoAposAceite,
                    senhas, validador, administrador);
        }

        private static boolean habilitada(Environment ambiente, String propriedade) {
            return ambiente.getProperty("app.tenant." + propriedade, Boolean.class, false);
        }
    }
}
