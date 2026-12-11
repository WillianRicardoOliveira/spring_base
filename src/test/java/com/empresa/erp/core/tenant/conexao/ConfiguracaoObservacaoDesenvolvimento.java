package com.empresa.erp.core.tenant.conexao;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import jakarta.validation.Validator;
import org.springframework.transaction.PlatformTransactionManager;
import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.security.service.TokenOpacoService;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.plataforma.organizacao.convite.config.ConviteOrganizacaoProperties;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;

/** Importação opt-in. A identidade e o diretório do runtime não são reutilizados. */
@Profile("dev")
public class ConfiguracaoObservacaoDesenvolvimento {
    private static final UUID UUID_P03 = UUID.fromString("d6b33b75-f309-11f1-9e36-ecc103c8e41e");

    private static final String PREFIXO = "app.tenant.provisionamento.observacao.";

    @Bean
    AdaptadorObservacaoProvisionamentoMySql observacaoProvisionamentoMySql(Environment ambiente,
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools,
            OperacaoProvisionamentoTenantPlataformaRepository operacoes,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager plataforma,
            ValidadorSchemaTenant validadorSchema, TokenOpacoService tokens,
            ObjectProvider<ChaveConviteProvisionamentoPort> chaves,
            ObjectProvider<ConviteOrganizacaoProperties> propriedadesConvite,
            ObjectProvider<EntregaConviteProvisionamentoPort> entrega, ContextoOrigemPersistencia origem,
            PasswordEncoder senhas, Validator validador,
            ObjectProvider<RegistroObservacaoProvisionamento.ProvaAdocao> memorias,
            @Qualifier("memoriaRuntimeAdocaoDev") ObjectProvider<ResolvedorCredencialBancoTenantPort> credenciaisMemoria) {
        try {
            if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                    || !System.getProperty("os.name", "").startsWith("Windows")) {
                throw configuracaoInvalida();
            }
            if ("MEMORIA".equals(ambiente.getProperty(PREFIXO + "fonte"))) {
                validarEscopoAdocao(ambiente);
                var memoria = memorias.getObject();
                Duration prazo = Duration.parse(ambiente.getRequiredProperty(PREFIXO + "prazo-maximo"));
                int concorrencia = ambiente.getRequiredProperty(PREFIXO + "concorrencia-maxima", Integer.class);
                if (concorrencia <= 0 || prazo.isZero() || prazo.isNegative()
                        || prazo.compareTo(Duration.ofMillis(Integer.MAX_VALUE)) > 0) {
                    throw configuracaoInvalida();
                }
                // A política plataforma-only impede pools empresariais. A comprovação
                // local usa política própria, exata e somente leitura para o loopback.
                var politicaLeitura = new PoliticaDestinoTenantProperties(
                        PoliticaDestinoTenant.Ambiente.DESENVOLVIMENTO, true, java.util.Map.of(1L,
                                new PoliticaDestinoTenantProperties.DestinoProperties(
                                        "localhost", 63268, java.util.List.of("127.0.0.1"))));
                var leitura = new CredenciaisProvisionamentoMySql(politicaLeitura, pools.parametrosPool(),
                        null, credenciaisMemoria.getObject(),
                        null, concorrencia, false, false, false);
                return new AdaptadorObservacaoProvisionamentoMySql(memoria,
                        (destino, prova, limite) -> EstadoEfeito.INDETERMINADO, operacoes,
                        plataforma, prazo, concorrencia, null, leitura, validadorSchema, null,
                        null, origem, tokens, 0, senhas, validador, null);
            }
            Path registro = Path.of(ambiente.getRequiredProperty(PREFIXO + "registro-diretorio"));
            Path runtime = Path.of(ambiente.getRequiredProperty("app.tenant.credenciais-dpapi.diretorio"));
            Duration prazo = Duration.parse(ambiente.getRequiredProperty(PREFIXO + "prazo-maximo"));
            int concorrencia = ambiente.getRequiredProperty(PREFIXO + "concorrencia-maxima", Integer.class);
            if (!diretoriosSeparados(registro, runtime) || concorrencia <= 0 || prazo.isZero()
                    || prazo.isNegative() || prazo.compareTo(Duration.ofMillis(Integer.MAX_VALUE)) > 0) {
                throw configuracaoInvalida();
            }
            var fonte = new RegistroObservacaoProvisionamento.ArquivoProtegido(registro,
                    ambiente.getRequiredProperty(PREFIXO + "chave-publica-ed25519"));
            boolean p03 = Boolean.TRUE.equals(ambiente.getProperty("app.tenant.isolado.p03-63267", Boolean.class));
            String modo = ambiente.getProperty(PREFIXO + "fonte", "VISAO_MYSQL");
            if (ambiente.getProperty("app.tenant.adocao-dev.observacao-assinada", Boolean.class, false)) {
                validarFonteAdocao(ambiente, registro);
                RegistroObservacaoProvisionamento.ArquivoProtegido.verificarDiretorioLeitura(registro);
                RegistroObservacaoProvisionamento somenteAdocao = identidade -> fonte.consultar(identidade)
                        .filter(prova -> prova.comprovacao() == RegistroObservacaoProvisionamento.Comprovacao.ADOCAO_CONFIRMADA
                                && identidade.etapa() == Etapa.CRIAR_BANCO
                                && ObservadorAdocaoBancoTenant.INSTANCIA.equals(prova.servidorUuid())
                                && ((prova.operacaoId() == 1 && prova.tenantId() == 1 && prova.localizacaoId() == 1
                                        && "erp_dpt_dev_a".equals(prova.banco()))
                                    || (prova.operacaoId() == 2 && prova.tenantId() == 2 && prova.localizacaoId() == 3
                                        && "erp_dpt_dev_b".equals(prova.banco()))));
                return new AdaptadorObservacaoProvisionamentoMySql(somenteAdocao,
                        (destino, prova, limite) -> EstadoEfeito.INDETERMINADO, operacoes,
                        plataforma, prazo, concorrencia, null, null, validadorSchema, null,
                        null, origem, tokens, 0, senhas, validador, null);
            }
            Path credenciais = Path.of(ambiente.getRequiredProperty(PREFIXO + "credenciais-diretorio"));
            if (!diretoriosSeparados(registro, credenciais) || !diretoriosSeparados(credenciais, runtime)) {
                throw configuracaoInvalida();
            }
            AdaptadorObservacaoProvisionamentoMySql.Observador sonda;
            if (p03 && "ASSINADA".equals(modo)) {
                String origemAssinada = ambiente.getRequiredProperty(PREFIXO + "origem-assinada");
                if (!origemAssinada.matches("[A-Za-z0-9._-]{1,100}")) {
                    throw configuracaoInvalida();
                }
                var log = org.slf4j.LoggerFactory.getLogger("erp.dpt.operacao.alertas");
                sonda = (destino, prova, limite) -> {
                    var resultado = AdaptadorObservacaoProvisionamentoMySql.observarAssinada(destino, prova, origemAssinada, UUID_P03, Instant.now(), limite);
                    if (resultado == EstadoEfeito.INDETERMINADO) {
                        log.debug("ocorrencia=OBSERVACAO_PROVISIONAMENTO categoria={}",
                                prova == null ? "AUSENTE" : "INCOMPATIVEL_OU_INDETERMINADA");
                    }
                    return resultado;
                };
            } else if ("VISAO_MYSQL".equals(modo) && !p03) {
                var dpapi = new ResolvedorCredencialBancoTenantDpapi(credenciais, prazo, concorrencia);
                var mysql = new SondaObservacaoProvisionamentoMySql(
                        politica, pools.parametrosPool(), dpapi, concorrencia);
                sonda = mysql::observar;
            } else {
                throw configuracaoInvalida();
            }
            var criador = configurarCriador(ambiente, politica, pools, registro, credenciais, runtime,
                    prazo, concorrencia);
            return new AdaptadorObservacaoProvisionamentoMySql(fonte, sonda, operacoes,
                    plataforma, prazo, concorrencia, criador,
                    configurarCredenciais(ambiente, politica, pools, registro, credenciais, runtime, prazo, concorrencia),
                    validadorSchema, configurarRegistroConvite(ambiente, politica, pools, tokens, chaves,
                            propriedadesConvite, registro, credenciais, runtime, prazo, concorrencia),
                    configurarFluxoConvite(ambiente, politica, pools, chaves, entrega,
                            registro, credenciais, runtime, prazo, concorrencia), origem, tokens, prazoAposAceite(ambiente), senhas, validador,
                    configurarAdministrador(ambiente, politica, pools, validadorSchema, registro, credenciais,
                            runtime, prazo, concorrencia));
        } catch (RuntimeException | java.io.IOException falha) {
            throw configuracaoInvalida();
        }
    }

    static void validarFonteAdocao(Environment ambiente, Path registro) {
        validarEscopoAdocao(ambiente);
        if (!"ASSINADA".equals(ambiente.getProperty(PREFIXO + "fonte"))
                || registro == null || registro.getFileName() == null
                || !"adocao-dev-63268".equalsIgnoreCase(registro.getFileName().toString())) {
            throw configuracaoInvalida();
        }
    }

    static void validarEscopoAdocao(Environment ambiente) {
        if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                || !ambiente.getProperty("app.tenant.adocao-dev.habilitada", Boolean.class, false)
                || ambiente.getProperty("app.tenant.isolado.p03-63267", Boolean.class, false)
                || !"ADOCAO_MYSQL_DEV".equals(ambiente.getProperty(PREFIXO + "origem-assinada"))
                || !"127.0.0.1".equals(ambiente.getProperty("server.address"))
                || !"jdbc:mysql://127.0.0.1:63268/erp_dpt_dev_central".equals(
                        ambiente.getProperty("app.datasource.plataforma.url"))
                || !"dpt_dev_rt_c".equals(ambiente.getProperty("app.datasource.plataforma.username"))
                || !"VERIFY_IDENTITY".equals(ambiente.getProperty(
                        "app.datasource.plataforma.hikari.data-source-properties[sslMode]"))) {
            throw configuracaoInvalida();
        }
    }

    private static AdministradorProvisionamentoMySql configurarAdministrador(Environment ambiente,
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools,
            ValidadorSchemaTenant validador, Path registro, Path observacao, Path runtime,
            Duration prazo, int concorrencia) {
        String caminho = ambiente.getProperty("app.tenant.provisionamento.admin.credenciais-diretorio");
        if (caminho == null) {
            return null;
        }
        Path diretorio = Path.of(caminho);
        if (!diretoriosSeparados(diretorio, registro) || !diretoriosSeparados(diretorio, observacao)
                || !diretoriosSeparados(diretorio, runtime)) {
            throw configuracaoInvalida();
        }
        for (String propriedade : new String[]{
                "app.tenant.provisionamento.criacao.credenciais-diretorio",
                "app.tenant.provisionamento.migration.credenciais-diretorio",
                "app.tenant.provisionamento.convite.credenciais-diretorio",
                "app.tenant.provisionamento.convite.chaves-dpapi.diretorio",
                "app.tenant.provisionamento.fluxo-convite.credenciais-diretorio"}) {
            String separado = ambiente.getProperty(propriedade);
            if (separado != null && !diretoriosSeparados(diretorio, Path.of(separado))) {
                throw configuracaoInvalida();
            }
        }
        return new AdministradorProvisionamentoMySql(politica, pools.parametrosPool(),
                new ResolvedorCredencialBancoTenantDpapi(diretorio, prazo, concorrencia), validador,
                ambiente.getRequiredProperty("app.tenant.provisionamento.admin.host-conta"),
                ambiente.getRequiredProperty("app.tenant.provisionamento.criacao.conta"), concorrencia);
    }

    private static int prazoAposAceite(Environment ambiente) {
        if (ambiente.getProperty("app.tenant.provisionamento.fluxo-convite.credenciais-diretorio") == null) {
            return 0;
        }
        Duration prazo = Duration.parse(ambiente.getRequiredProperty("app.tenant.provisionamento.prazo-inicial"));
        int millis = Math.toIntExact(prazo.toMillis());
        if (millis <= 0 || !prazo.equals(Duration.ofMillis(millis))) {
            throw configuracaoInvalida();
        }
        return millis;
    }

    private static FluxoConviteProvisionamentoMySql configurarFluxoConvite(Environment ambiente,
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools,
            ObjectProvider<ChaveConviteProvisionamentoPort> chaves,
            ObjectProvider<EntregaConviteProvisionamentoPort> entrega, Path registro, Path observacao,
            Path runtime, Duration prazo, int concorrencia) {
        String caminho = ambiente.getProperty("app.tenant.provisionamento.fluxo-convite.credenciais-diretorio");
        if (caminho == null) {
            return null;
        }
        Path diretorio = Path.of(caminho);
        if (!diretoriosSeparados(diretorio, registro) || !diretoriosSeparados(diretorio, observacao)
                || !diretoriosSeparados(diretorio, runtime)) {
            throw configuracaoInvalida();
        }
        for (String propriedade : new String[]{
                "app.tenant.provisionamento.criacao.credenciais-diretorio",
                "app.tenant.provisionamento.migration.credenciais-diretorio",
                "app.tenant.provisionamento.convite.credenciais-diretorio",
                "app.tenant.provisionamento.convite.chaves-dpapi.diretorio"}) {
            String separado = ambiente.getProperty(propriedade);
            if (separado != null && !diretoriosSeparados(diretorio, Path.of(separado))) {
                throw configuracaoInvalida();
            }
        }
        return new FluxoConviteProvisionamentoMySql(politica, pools.parametrosPool(),
                new ResolvedorCredencialBancoTenantDpapi(diretorio, prazo, concorrencia),
                chaves.getObject(), entrega.getIfAvailable(),
                ambiente.getRequiredProperty("app.tenant.provisionamento.fluxo-convite.host-conta"),
                ambiente.getRequiredProperty("app.tenant.provisionamento.criacao.conta"), concorrencia);
    }

    private static RegistroConviteProvisionamentoMySql configurarRegistroConvite(Environment ambiente,
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools, TokenOpacoService tokens,
            ObjectProvider<ChaveConviteProvisionamentoPort> chaves,
            ObjectProvider<ConviteOrganizacaoProperties> propriedades,
            Path registro, Path observacao, Path runtime, Duration prazo, int concorrencia) {
        String caminho = ambiente.getProperty("app.tenant.provisionamento.convite.credenciais-diretorio");
        if (caminho == null) {
            return null;
        }
        Path diretorio = Path.of(caminho);
        Path criacao = Path.of(ambiente.getRequiredProperty("app.tenant.provisionamento.criacao.credenciais-diretorio"));
        Path migration = Path.of(ambiente.getRequiredProperty("app.tenant.provisionamento.migration.credenciais-diretorio"));
        if (!diretoriosSeparados(diretorio, registro) || !diretoriosSeparados(diretorio, observacao)
                || !diretoriosSeparados(diretorio, runtime) || !diretoriosSeparados(diretorio, criacao)
                || !diretoriosSeparados(diretorio, migration)) {
            throw configuracaoInvalida();
        }
        return new RegistroConviteProvisionamentoMySql(politica, pools.parametrosPool(),
                new ResolvedorCredencialBancoTenantDpapi(diretorio, prazo, concorrencia),
                chaves.getObject(), propriedades.getObject(), tokens,
                ambiente.getRequiredProperty("app.tenant.provisionamento.convite.host-conta"),
                ambiente.getRequiredProperty("app.tenant.provisionamento.criacao.conta"), concorrencia);
    }

    private static CredenciaisProvisionamentoMySql configurarCredenciais(Environment ambiente,
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools,
            Path registro, Path observacao, Path runtime, Duration prazo, int concorrencia) {
        String caminho = ambiente.getProperty("app.tenant.provisionamento.migration.credenciais-diretorio");
        if (caminho == null) {
            return null;
        }
        Path migration = Path.of(caminho);
        Path criacao = Path.of(ambiente.getRequiredProperty("app.tenant.provisionamento.criacao.credenciais-diretorio"));
        if (!diretoriosSeparados(migration, registro) || !diretoriosSeparados(migration, observacao)
                || !diretoriosSeparados(migration, runtime) || !diretoriosSeparados(migration, criacao)) {
            throw configuracaoInvalida();
        }
        return new CredenciaisProvisionamentoMySql(politica, pools.parametrosPool(),
                new ResolvedorCredencialBancoTenantDpapi(migration, prazo, concorrencia),
                new ResolvedorCredencialBancoTenantDpapi(runtime, prazo, concorrencia),
                ambiente.getRequiredProperty("app.tenant.provisionamento.criacao.conta"), concorrencia, Boolean.TRUE.equals(
                        ambiente.getProperty("app.tenant.diario.vinculos-habilitados", Boolean.class)) || Boolean.TRUE.equals(
                        ambiente.getProperty("app.tenant.diario.perfis-habilitados", Boolean.class)) || Boolean.TRUE.equals(
                        ambiente.getProperty("app.tenant.diario.troca-senha-habilitada", Boolean.class)) || Boolean.TRUE.equals(
                        ambiente.getProperty("app.tenant.diario.identidades-habilitadas", Boolean.class)), Boolean.TRUE.equals(
                        ambiente.getProperty("app.tenant.logout-recuperacao.habilitada", Boolean.class))
                        && Boolean.TRUE.equals(ambiente.getProperty(
                                "app.tenant.logout-recuperacao.produtor-habilitado", Boolean.class)), Boolean.TRUE.equals(
                        ambiente.getProperty("app.tenant.diario.reset-senha-habilitada", Boolean.class)));
    }

    private static CriadorBancoEmpresarialMySql configurarCriador(Environment ambiente,
            PoliticaDestinoTenantProperties politica, GerenciadorPoolsTenantProperties pools,
            Path registro, Path observacao, Path runtime, Duration prazo, int concorrencia) {
        String prefixo = "app.tenant.provisionamento.criacao.";
        String caminho = ambiente.getProperty(prefixo + "credenciais-diretorio");
        String referencia = ambiente.getProperty(prefixo + "referencia");
        String conta = ambiente.getProperty(prefixo + "conta");
        if (caminho == null && referencia == null && conta == null) {
            return null;
        }
        if (caminho == null || referencia == null || conta == null) {
            throw configuracaoInvalida();
        }
        Path diretorio = Path.of(caminho);
        if (!diretoriosSeparados(diretorio, registro) || !diretoriosSeparados(diretorio, observacao)
                || !diretoriosSeparados(diretorio, runtime)) {
            throw configuracaoInvalida();
        }
        var dpapi = new ResolvedorCredencialBancoTenantDpapi(diretorio, prazo, concorrencia);
        return new CriadorBancoEmpresarialMySql(politica, pools.parametrosPool(),
                dpapi, referencia, conta, concorrencia);
    }

    private static boolean diretoriosSeparados(Path a, Path b) {
        return a.isAbsolute() && b.isAbsolute() && a.equals(a.normalize()) && b.equals(b.normalize())
                && !a.startsWith(b) && !b.startsWith(a);
    }

    private static IllegalStateException configuracaoInvalida() {
        return new IllegalStateException("Configuracao da observacao de provisionamento invalida.");
    }
}
