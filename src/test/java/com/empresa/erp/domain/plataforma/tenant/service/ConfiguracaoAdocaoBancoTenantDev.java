package com.empresa.erp.domain.plataforma.tenant.service;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Function;

import org.hibernate.SessionFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.identificador.SubdominioTenant;
import com.empresa.erp.core.tenant.servidor.HostnameServidorBanco;
import com.empresa.erp.domain.plataforma.servidorBanco.model.ServidorBancoModel;
import com.empresa.erp.domain.plataforma.organizacao.convite.record.ConviteOrganizacaoRecord;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.model.TenantModel;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceUnit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

@TestConfiguration(proxyBeanMethods = false)
@Profile("dev")
@ConditionalOnProperty(name = "app.tenant.adocao-dev.habilitada", havingValue = "true")
public class ConfiguracaoAdocaoBancoTenantDev {
    private static final int PORTA = 63268;
    private static final String CENTRAL = "erp_dpt_dev_central";
    private static final String INSTANCIA = "9ad6808a-f33d-11f1-bc95-f854f684813e";
    private static final String PREFIXO_URL = "jdbc:mysql://127.0.0.1:63268/erp_dpt_dev_central";
    private static final String CONTA_CADASTRO = "dpt_dev_cadastro";
    private static final String CONTA_CANDIDATA = "dpt_dev_candidata";
    private static final String CONTA_HABILITACAO = "dpt_dev_habilitar";
    private static final String HOST_SERVIDOR = "localhost";
    private static final String URL_HABILITACAO = "jdbc:mysql://localhost:63268/erp_dpt_dev_central";
    private static final long SERVIDOR_AUTORIZADO = 1L;
    private static final String TENANT_A = "dpt-dev-a";
    private static final String TENANT_B = "dpt-dev-b";

    private static final String TLS = "app.datasource.plataforma.hikari.data-source-properties";
    private static final String AUTORIDADE = "PLATAFORMA_TENANT_PROVISIONAR";

    @Bean
    CadastroInicial cadastroInicialAdocaoDev(Environment ambiente, ContextoOrigemPersistencia origem,
            RegistroLocalizacaoCandidataService registro) {
        if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                || !System.getProperty("os.name", "").startsWith("Windows")
                || !PREFIXO_URL.equals(ambiente.getProperty("app.datasource.plataforma.url"))
                || !"dpt_dev_rt_c".equals(ambiente.getProperty("app.datasource.plataforma.username"))
                || !"127.0.0.1".equals(ambiente.getProperty("server.address"))
                || !ambiente.getProperty("app.tenant.dev.somente-plataforma", Boolean.class, false)
                || !"VERIFY_IDENTITY".equals(ambiente.getProperty(TLS + "[sslMode]"))
                || !"false".equals(ambiente.getProperty(TLS + "[fallbackToSystemTrustStore]"))
                || !"PKCS12".equals(ambiente.getProperty(TLS + "[trustCertificateKeyStoreType]"))) {
            throw new IllegalStateException("Adoção restrita ao catálogo isolado de desenvolvimento.");
        }
        var cadastro = conexao(ambiente, CONTA_CADASTRO, "app.tenant.adocao-dev.senha-cadastro");
        var habilitacao = ambiente.getProperty("app.tenant.adocao-dev.habilitacao-habilitada", Boolean.class, false)
                ? conexao(ambiente, CONTA_HABILITACAO, "app.tenant.adocao-dev.senha-habilitacao") : null;
        DestinosCandidatas destinos = null;
        if (ambiente.getProperty("app.tenant.adocao-dev.candidatas-habilitadas", Boolean.class, false)) {
            registro.exigirGuardaCompativelComSessaoDev();
            destinos = new DestinosCandidatas(
                    conexao(ambiente, CONTA_CANDIDATA, "app.tenant.adocao-dev.senha-candidata"),
                    ambiente.getRequiredProperty("app.tenant.adocao-dev.referencia-a"),
                    ambiente.getRequiredProperty("app.tenant.adocao-dev.referencia-b"));
        }
        return new CadastroInicial(origem, cadastro, habilitacao, registro, destinos);
    }

    private static Properties conexao(Environment ambiente, String conta, String propriedadeSenha) {
        var propriedades = new Properties();
        propriedades.setProperty("user", conta);
        propriedades.setProperty("password", ambiente.getRequiredProperty(propriedadeSenha));
        propriedades.setProperty("connectTimeout", "5000");
        propriedades.setProperty("socketTimeout", "10000");
        for (String chave : new String[]{"sslMode", "trustCertificateKeyStoreUrl", "trustCertificateKeyStorePassword",
                "trustCertificateKeyStoreType", "fallbackToSystemTrustStore"}) {
            propriedades.setProperty(chave, ambiente.getRequiredProperty(TLS + "[" + chave + "]"));
        }
        return propriedades;
    }

    @RestController
    @Profile("dev")
    @ConditionalOnProperty(name = "app.tenant.adocao-dev.habilitada", havingValue = "true")
    public static class ComandoCadastro {
        private final CadastroInicial cadastro;

        ComandoCadastro(CadastroInicial cadastro) {
            this.cadastro = cadastro;
        }

        @PostMapping(path = "/plataforma/desenvolvimento/adocao/cadastro-inicial",
                consumes = MediaType.APPLICATION_JSON_VALUE)
        @PreAuthorize("hasAuthority('" + AUTORIDADE + "')")
        public ResponseEntity<Resultado> cadastrar(@Valid @RequestBody DadosCadastro dados) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .body(cadastro.cadastrar(dados.chave(), HOST_SERVIDOR));
        }
    }

    @RestController
    @Profile("dev")
    @ConditionalOnProperty(name = {"app.tenant.adocao-dev.habilitada",
            "app.tenant.adocao-dev.habilitacao-habilitada"}, havingValue = "true")
    public static class ComandoHabilitacao {
        private final CadastroInicial cadastro;

        ComandoHabilitacao(CadastroInicial cadastro) {
            this.cadastro = cadastro;
        }

        @PostMapping(path = "/plataforma/desenvolvimento/adocao/habilitar-servidor",
                consumes = MediaType.APPLICATION_JSON_VALUE)
        @PreAuthorize("hasAuthority('" + AUTORIDADE + "')")
        public ResponseEntity<Habilitacao> habilitar(@Valid @RequestBody DadosCadastro dados) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cadastro.habilitar(dados.chave()));
        }
    }

    @RestController
    @Profile("dev")
    @ConditionalOnProperty(name = {"app.tenant.adocao-dev.habilitada",
            "app.tenant.adocao-dev.candidatas-habilitadas"}, havingValue = "true")
    public static class ComandoCandidata {
        private final CadastroInicial cadastro;

        ComandoCandidata(CadastroInicial cadastro) {
            this.cadastro = cadastro;
        }

        @PostMapping(path = "/plataforma/desenvolvimento/adocao/candidatas",
                consumes = MediaType.APPLICATION_JSON_VALUE)
        @PreAuthorize("hasAuthority('" + AUTORIDADE + "')")
        public ResponseEntity<RegistroLocalizacaoCandidataService.Resultado> registrar(
                @Valid @RequestBody DadosCandidata dados) {
            var resultado = cadastro.registrarCandidata(dados.tenantId(), dados.banco());
            var status = resultado.localizacaoId() == null ? HttpStatus.CONFLICT
                    : resultado.criada() ? HttpStatus.CREATED : HttpStatus.OK;
            return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(resultado);
        }
    }

    @RestController
    @Profile("dev")
    @ConditionalOnProperty(name = {"app.tenant.adocao-dev.habilitada",
            "app.tenant.adocao-dev.admissao-habilitada"}, havingValue = "true")
    public static class ComandoAdmissao {
        private final CadastroInicial cadastro;
        private final OperacaoProvisionamentoTenantPlataformaRepository operacoes;
        private final Properties propriedades;

        ComandoAdmissao(CadastroInicial cadastro, OperacaoProvisionamentoTenantPlataformaRepository operacoes,
                Environment ambiente) {
            this.cadastro = cadastro;
            this.operacoes = operacoes;
            this.propriedades = conexao(ambiente, "dpt_dev_adocao", "app.tenant.adocao-dev.senha-admissao");
        }

        @PostMapping(path = "/plataforma/desenvolvimento/adocao/admissoes", consumes = MediaType.APPLICATION_JSON_VALUE)
        @PreAuthorize("hasAuthority('" + AUTORIDADE + "')")
        public ResponseEntity<OperacaoProvisionamentoTenantPlataformaRepository.Admissao> admitir(
                @Valid @RequestBody DadosAdmissao dados) {
            CadastroInicial.exigirChave(dados.chave());
            var resultado = cadastro.executar(URL_HABILITACAO, propriedades, Connection.TRANSACTION_READ_COMMITTED,
                    central -> {
                        cadastro.conferirInstancia(central, "dpt_dev_adocao");
                        long ator = OperadorCatalogoTenant.exigir(cadastro.origem, central, AUTORIDADE);
                        var convite = new ConviteOrganizacaoRecord(dados.convite().nomeOrganizacao().strip(),
                                dados.convite().emailAdministrador().strip().toLowerCase(java.util.Locale.ROOT));
                        return operacoes.admitirAdocaoDev(central, dados.tenantId(), dados.localizacaoId(),
                                dados.chave(), ator, 900_000, convite);
                    });
            return ResponseEntity.status(switch (resultado.resultado()) {
                case CRIADA -> HttpStatus.CREATED;
                case REPETIDA -> HttpStatus.OK;
                case SOLICITANTE_INATIVO -> HttpStatus.FORBIDDEN;
                default -> HttpStatus.CONFLICT;
            }).cacheControl(CacheControl.noStore()).body(resultado);
        }
    }

    @RestController
    @Profile("dev")
    @ConditionalOnProperty(name = {"app.tenant.adocao-dev.habilitada",
            "app.tenant.adocao-dev.reserva-habilitada"}, havingValue = "true")
    public static class ComandoReserva {
        private final CadastroInicial cadastro;
        private final ReconciliacaoProvisionamentoTenantService reconciliacao;
        private final Properties propriedades;

        ComandoReserva(CadastroInicial cadastro, ReconciliacaoProvisionamentoTenantService reconciliacao,
                Environment ambiente) {
            this.cadastro = cadastro;
            this.reconciliacao = reconciliacao;
            this.propriedades = conexao(ambiente, "dpt_dev_posse", "app.tenant.adocao-dev.senha-posse");
        }

        @PostMapping(path = "/plataforma/desenvolvimento/adocao/reservas", consumes = MediaType.APPLICATION_JSON_VALUE)
        @PreAuthorize("hasAuthority('" + ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO + "')")
        public ResponseEntity<OperacaoProvisionamentoTenantPlataformaRepository.IntencaoEfeito> reservar(
                @Valid @RequestBody DadosReserva dados) {
            var despacho = cadastro.executar(URL_HABILITACAO, propriedades, Connection.TRANSACTION_READ_COMMITTED,
                    central -> {
                        cadastro.conferirInstancia(central, "dpt_dev_posse");
                        return reconciliacao.retomarAdocaoDev(central, dados.operacaoId());
                    });
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(despacho);
        }
    }

    @RestController
    @Profile("dev")
    @ConditionalOnProperty(name = {"app.tenant.adocao-dev.habilitada",
            "app.tenant.adocao-dev.autoridades-habilitadas"}, havingValue = "true")
    public static class ComandoAutoridades {
        private final CadastroInicial cadastro;
        private final AtribuicaoAutoridadeTenantService atribuicoes;
        private final AssociacaoOperadorTenantService associacoes;

        ComandoAutoridades(CadastroInicial cadastro, AtribuicaoAutoridadeTenantService atribuicoes,
                AssociacaoOperadorTenantService associacoes) {
            this.cadastro = cadastro;
            this.atribuicoes = atribuicoes;
            this.associacoes = associacoes;
        }

        @PostMapping("/plataforma/desenvolvimento/adocao/autorizar-reconciliador")
        @PreAuthorize("hasAuthority('" + AtribuicaoAutoridadeTenantService.AUTORIDADE + "')")
        public ResponseEntity<Void> autorizarReconciliador() {
            cadastro.executar(URL_HABILITACAO, cadastro.conexaoSegregada, Connection.TRANSACTION_READ_COMMITTED, central -> {
                cadastro.conferirInstancia(central, CONTA_CADASTRO);
                long ator = OperadorCatalogoTenant.exigir(cadastro.origem, central,
                        AtribuicaoAutoridadeTenantService.AUTORIDADE);
                if (ator != 2) {
                    throw new org.springframework.security.access.AccessDeniedException("Atribuidor dev incompatível.");
                }
                atribuirEAssociar(central);
                return null;
            });
            return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        }

        void atribuirEAssociar(EntityManager central) {
            if (atribuicoes.atribuir(central, 3, AtribuicaoAutoridadeTenantService.AutoridadeOperacional.RECONCILIAR)
                    == AtribuicaoAutoridadeTenantService.Resultado.INELEGIVEL
                    || associacoes.associar(central, 3, 3) == AssociacaoOperadorTenantService.Resultado.INELEGIVEL) {
                throw new IllegalStateException("Atribuição auditada do reconciliador inelegível.");
            }
        }
    }

    @RestController
    @Profile("dev")
    @ConditionalOnProperty(name = {"app.tenant.adocao-dev.habilitada",
            "app.tenant.adocao-dev.checkpoints-habilitados"}, havingValue = "true")
    public static class ComandoCheckpointAdocao {
        private final CadastroInicial cadastro;
        private final OperacaoProvisionamentoTenantPlataformaRepository operacoes;
        private final com.empresa.erp.core.tenant.conexao.AdaptadorObservacaoProvisionamentoMySql observacao;
        private final Properties propriedades;

        ComandoCheckpointAdocao(CadastroInicial cadastro, OperacaoProvisionamentoTenantPlataformaRepository operacoes,
                com.empresa.erp.core.tenant.conexao.AdaptadorObservacaoProvisionamentoMySql observacao,
                Environment ambiente) {
            this.cadastro = cadastro;
            this.operacoes = operacoes;
            this.observacao = observacao;
            this.propriedades = conexao(ambiente, "dpt_dev_posse", "app.tenant.adocao-dev.senha-posse");
        }

        @PostMapping(path = "/plataforma/desenvolvimento/adocao/checkpoints", consumes = MediaType.APPLICATION_JSON_VALUE)
        @PreAuthorize("hasAuthority('" + ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO + "')")
        public ResponseEntity<Void> confirmar(@Valid @RequestBody DadosCheckpoint dados) {
            var observado = cadastro.executar(URL_HABILITACAO, propriedades, Connection.TRANSACTION_READ_COMMITTED,
                    central -> {
                        exigirOperador(central);
                        return operacoes.prepararCheckpointAdocaoDev(central, dados.operacaoId());
                    });
            if (observado.identidade().etapa() != dados.etapa()) {
                return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore()).build();
            }
            var vigente = observacao.verificarCheckpointAdocaoDev(observado)
                    .orElseThrow(() -> new IllegalStateException("Evidência do checkpoint não confirmada."));
            cadastro.executar(URL_HABILITACAO, propriedades, Connection.TRANSACTION_READ_COMMITTED, central -> {
                long ator = exigirOperador(central);
                operacoes.confirmarCheckpointAdocaoDev(central, observado, ator, vigente);
                return null;
            });
            return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        }

        private long exigirOperador(EntityManager central) {
            cadastro.conferirInstancia(central, "dpt_dev_posse");
            long ator = OperadorCatalogoTenant.exigir(cadastro.origem, central,
                    ReconciliacaoProvisionamentoTenantService.AUTORIDADE_RECONCILIACAO);
            if (ator != 3) {
                throw new org.springframework.security.access.AccessDeniedException("Reconciliador dev incompatível.");
            }
            return ator;
        }
    }

    public record DadosCheckpoint(@NotNull @Positive Long operacaoId,
            @NotNull com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa etapa) {
    }

    public record DadosReserva(@NotNull @Positive Long operacaoId) {
    }

    public record DadosAdmissao(@NotNull @Positive Long tenantId, @NotNull @Positive Long localizacaoId,
            @NotNull UUID chave, @Valid @NotNull ConviteOrganizacaoRecord convite) {
    }

    public record DadosCandidata(@NotNull @Positive Long tenantId, @NotBlank String banco) {
    }

    private record DestinosCandidatas(Properties conexao, String referenciaA, String referenciaB) {
        private DestinosCandidatas {
            if (referenciaA.isBlank() || referenciaB.isBlank() || referenciaA.equals(referenciaB)) {
                throw new IllegalStateException("Referências segregadas A/B obrigatórias.");
            }
        }
    }

    static boolean parAutorizado(long tenant, String banco, long a, long b) {
        return a > 0 && b > 0 && a != b
                && (tenant == a && "erp_dpt_dev_a".equals(banco) || tenant == b && "erp_dpt_dev_b".equals(banco));
    }

    public record DadosCadastro(@NotNull UUID chave) {
    }

    public static class CadastroInicial {
        @PersistenceUnit(unitName = "plataforma")
        private EntityManagerFactory fabricaCentral;
        private final ContextoOrigemPersistencia origem;
        private final Properties conexaoSegregada;
        private final Properties conexaoHabilitacao;
        private final RegistroLocalizacaoCandidataService registro;
        private final DestinosCandidatas destinos;

        CadastroInicial(ContextoOrigemPersistencia origem, Properties conexaoSegregada) {
            this(origem, conexaoSegregada, null, null, null);
        }

        CadastroInicial(ContextoOrigemPersistencia origem, Properties conexaoSegregada,
                Properties conexaoHabilitacao, RegistroLocalizacaoCandidataService registro,
                DestinosCandidatas destinos) {
            this.registro = registro;
            this.destinos = destinos;
            this.origem = origem;
            this.conexaoHabilitacao = conexaoHabilitacao;
            this.conexaoSegregada = conexaoSegregada;
        }

        public Resultado cadastrar(UUID chave, String hostname) {
            exigirChave(chave);
            var host = new HostnameServidorBanco(hostname);
            return executar(PREFIXO_URL, conexaoSegregada, central -> cadastrarNaSessao(central, chave, host));
        }

        public Habilitacao habilitar(UUID chave) {
            exigirChave(chave);
            if (conexaoHabilitacao == null) {
                throw new IllegalStateException("Habilitação do servidor indisponível.");
            }
            return executar(URL_HABILITACAO, conexaoHabilitacao, central -> habilitarNaSessao(central, chave));
        }

        public RegistroLocalizacaoCandidataService.Resultado registrarCandidata(long tenant, String banco) {
            if (destinos == null) {
                throw new IllegalStateException("Registro segregado de candidatas indisponível.");
            }
            try {
                return executarCandidata(tenant, banco, true);
            } catch (org.hibernate.exception.ConstraintViolationException falha) {
                String nome = falha.getConstraintName();
                if (falha.getErrorCode() != 1062 || (!"uk_localizacao_servidor_banco".equals(nome)
                        && !"localizacao_banco_tenant.uk_localizacao_servidor_banco".equals(nome))) {
                    throw falha;
                }
                return executarCandidata(tenant, banco, false);
            }
        }

        private RegistroLocalizacaoCandidataService.Resultado executarCandidata(long tenant, String banco,
                boolean inserir) {
            return executar(URL_HABILITACAO, destinos.conexao(), Connection.TRANSACTION_READ_COMMITTED,
                    central -> {
                        conferirInstancia(central, CONTA_CANDIDATA);
                        var servidor = (Number) central.createNativeQuery("""
                                SELECT revisao_catalogo FROM servidor_banco
                                WHERE id = :id AND hostname = :host AND porta = :porta AND estado_servidor = 'ATIVO'
                                FOR SHARE
                                """).setParameter("id", SERVIDOR_AUTORIZADO).setParameter("host", HOST_SERVIDOR)
                                .setParameter("porta", PORTA).getSingleResultOrNull();
                        if (servidor == null) {
                            return new RegistroLocalizacaoCandidataService.Resultado(null, false);
                        }
                        var vinculo = (Object[]) central.createNativeQuery("""
                                SELECT i.tenant_a_id, i.tenant_b_id
                                FROM tenant_cadastro_inicial_evento i
                                JOIN servidor_banco_habilitacao_dev h ON h.servidor_banco_id = i.servidor_banco_id
                                WHERE i.servidor_banco_id = :id AND h.revisao_resultante = :revisao
                                """).setParameter("id", SERVIDOR_AUTORIZADO)
                                .setParameter("revisao", servidor.longValue()).getSingleResultOrNull();
                        if (vinculo == null || !parAutorizado(tenant, banco,
                                ((Number) vinculo[0]).longValue(), ((Number) vinculo[1]).longValue())) {
                            return new RegistroLocalizacaoCandidataService.Resultado(null, false);
                        }
                        String referencia = "erp_dpt_dev_a".equals(banco) ? destinos.referenciaA() : destinos.referenciaB();
                        return registro.registrarDev(central, tenant, SERVIDOR_AUTORIZADO, banco, referencia, "20", inserir);
                    });
        }

        private static void exigirChave(UUID chave) {
            if (chave == null || new UUID(0, 0).equals(chave)) {
                throw new IllegalArgumentException("Chave de idempotência inválida.");
            }
        }

        private <T> T executar(String url, Properties propriedades, Function<EntityManager, T> operacao) {
            return executar(url, propriedades, Connection.TRANSACTION_REPEATABLE_READ, operacao);
        }

        private <T> T executar(String url, Properties propriedades, int isolamento,
                Function<EntityManager, T> operacao) {
            try (var conexao = DriverManager.getConnection(url, propriedades)) {
                conexao.setTransactionIsolation(isolamento);
                try (var central = fabricaCentral.unwrap(SessionFactory.class).withOptions()
                        .connection(conexao).openSession()) {
                    var transacao = central.beginTransaction();
                    try {
                        var resultado = operacao.apply(central);
                        transacao.commit();
                        return resultado;
                    } finally {
                        if (transacao.isActive()) {
                            transacao.rollback();
                        }
                    }
                }
            } catch (SQLException falha) {
                throw new IllegalStateException("Conexão segregada do catálogo indisponível.");
            }
        }

        private Habilitacao habilitarNaSessao(EntityManager central, UUID chave) {
            conferirInstancia(central, CONTA_HABILITACAO);
            long ator = OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
            var anterior = (Object[]) central.createNativeQuery("""
                    SELECT servidor_banco_id, autorizado_por, revisao_resultante
                    FROM servidor_banco_habilitacao_dev
                    WHERE chave_idempotencia = UUID_TO_BIN(:chave)
                    """).setParameter("chave", chave.toString()).getSingleResultOrNull();

            // O UPDATE condicional obtém o bloqueio exclusivo sem um grant de UPDATE na tabela inteira.
            String consultaServidor = """
                    SELECT CAST(porta AS SIGNED), hostname, estado_servidor, revisao_catalogo
                    FROM servidor_banco WHERE id = :id
                    """;
            var servidor = (Object[]) central.createNativeQuery(
                    anterior == null ? consultaServidor : consultaServidor + " FOR SHARE")
                    .setParameter("id", SERVIDOR_AUTORIZADO).getSingleResultOrNull();
            if (servidor == null || !HOST_SERVIDOR.equals(servidor[1])
                    || ((Number) servidor[0]).intValue() != PORTA) {
                throw new IllegalStateException("Servidor de desenvolvimento incompatível.");
            }

            long revisao = ((Number) servidor[3]).longValue();
            if (anterior != null) {
                if (((Number) anterior[0]).longValue() != SERVIDOR_AUTORIZADO
                        || ((Number) anterior[1]).longValue() != ator
                        || ((Number) anterior[2]).longValue() != revisao || !"ATIVO".equals(servidor[2])) {
                    throw new IllegalStateException("Habilitação incompatível com a chave ou revisão atual.");
                }
                return new Habilitacao(SERVIDOR_AUTORIZADO, revisao);
            }

            if (!"INATIVO".equals(servidor[2]) || revisao < 0 || revisao == Long.MAX_VALUE
                    || central.createNativeQuery("""
                            SELECT servidor_banco_id FROM tenant_cadastro_inicial_evento
                            WHERE servidor_banco_id = :id FOR SHARE
                            """).setParameter("id", SERVIDOR_AUTORIZADO).getSingleResultOrNull() == null
                    || central.createNativeQuery("""
                            UPDATE servidor_banco SET estado_servidor = 'ATIVO'
                            WHERE id = :id AND estado_servidor = 'INATIVO' AND revisao_catalogo = :revisao
                              AND hostname = :hostname AND porta = :porta
                            """).setParameter("id", SERVIDOR_AUTORIZADO).setParameter("revisao", revisao)
                            .setParameter("hostname", HOST_SERVIDOR).setParameter("porta", PORTA)
                            .executeUpdate() != 1) {
                throw new IllegalStateException("Servidor inelegível para habilitação.");
            }

            long resultante = ((Number) central.createNativeQuery("""
                    SELECT revisao_catalogo FROM servidor_banco WHERE id = :id AND estado_servidor = 'ATIVO'
                    """).setParameter("id", SERVIDOR_AUTORIZADO).getSingleResult()).longValue();
            if (resultante != revisao + 1 || central.createNativeQuery("""
                    INSERT INTO servidor_banco_habilitacao_dev
                        (chave_idempotencia, servidor_banco_id, autorizado_por, revisao_anterior, revisao_resultante)
                    VALUES (UUID_TO_BIN(:chave), :id, :ator, :revisao, :resultante)
                    """).setParameter("chave", chave.toString()).setParameter("id", SERVIDOR_AUTORIZADO)
                    .setParameter("ator", ator).setParameter("revisao", revisao).setParameter("resultante", resultante)
                    .executeUpdate() != 1) {
                throw new IllegalStateException("Habilitação sem auditoria ou revisão compatível.");
            }
            return new Habilitacao(SERVIDOR_AUTORIZADO, resultante);
        }

        private Resultado cadastrarNaSessao(EntityManager central, UUID chave, HostnameServidorBanco host) {
            conferirInstancia(central, CONTA_CADASTRO);
            long ator = OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
            var existente = (Object[]) central.createNativeQuery("""
                    SELECT evento.servidor_banco_id, evento.tenant_a_id, evento.tenant_b_id,
                           evento.autorizado_por, servidor.hostname, CAST(servidor.porta AS SIGNED),
                           a.subdominio, b.subdominio
                    FROM tenant_cadastro_inicial_evento evento
                    JOIN servidor_banco servidor ON servidor.id = evento.servidor_banco_id
                    JOIN tenant a ON a.id = evento.tenant_a_id
                    JOIN tenant b ON b.id = evento.tenant_b_id
                    WHERE evento.chave_idempotencia = UUID_TO_BIN(:chave)
                    FOR SHARE
                    """).setParameter("chave", chave.toString()).getSingleResultOrNull();
            if (existente != null) {
                if (((Number) existente[3]).longValue() != ator || !host.valor().equals(existente[4])
                        || ((Number) existente[5]).intValue() != PORTA || !TENANT_A.equals(existente[6])
                        || !TENANT_B.equals(existente[7])) {
                    throw new IllegalStateException("Cadastro de desenvolvimento incompatível com a chave.");
                }
                return new Resultado(((Number) existente[0]).longValue(), ((Number) existente[1]).longValue(),
                        ((Number) existente[2]).longValue());
            }

            var servidor = new ServidorBancoModel(host, PORTA);
            var a = new TenantModel(new SubdominioTenant(TENANT_A));
            var b = new TenantModel(new SubdominioTenant(TENANT_B));
            central.persist(servidor);
            central.persist(a);
            central.persist(b);
            central.flush();
            if (central.createNativeQuery("""
                    INSERT INTO tenant_cadastro_inicial_evento
                        (chave_idempotencia, servidor_banco_id, tenant_a_id, tenant_b_id, autorizado_por)
                    VALUES (UUID_TO_BIN(:chave), :servidor, :a, :b, :ator)
                    """).setParameter("chave", chave.toString()).setParameter("servidor", servidor.getId())
                    .setParameter("a", a.getId()).setParameter("b", b.getId()).setParameter("ator", ator)
                    .executeUpdate() != 1) {
                throw new IllegalStateException("Cadastro de desenvolvimento sem auditoria.");
            }
            return new Resultado(servidor.getId(), a.getId(), b.getId());
        }

        private void conferirInstancia(EntityManager central, String conta) {
            var instancia = (Object[]) central.createNativeQuery("""
                    SELECT DATABASE(), @@port, @@server_uuid, CURRENT_USER()
                    """).getSingleResult();
            var tls = (Object[]) central.createNativeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'").getSingleResult();
            if (!CENTRAL.equals(instancia[0]) || ((Number) instancia[1]).intValue() != PORTA
                    || !INSTANCIA.equals(instancia[2]) || !(conta + "@localhost").equals(instancia[3])
                    || !(tls[1] instanceof String cifra) || cifra.isBlank()) {
                throw new IllegalStateException("Destino do cadastro de desenvolvimento incompatível.");
            }
        }
    }

    public record Habilitacao(long servidorId, long revisao) {
    }

    public record Resultado(long servidorId, long tenantAId, long tenantBId) {
    }
}
