package com.empresa.erp.core.security.jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import com.empresa.erp.core.exception.AccessTokenException;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;

class TokenSecurityTest {

    private static final String SECRET = "segredo-super-seguro-para-testes";
    private static final String ISSUER = "erp-test";
    private static final Long EXPIRATION_MINUTES = 120L;

    private static final String AUDIENCE = "erp-api-teste";
    private static final String TIPO = "erp-access+jwt";

    private TokenSecurity tokenService;

    @BeforeEach
    void setUp() {
        tokenService = criarTokenSecurity(SECRET, ISSUER, EXPIRATION_MINUTES);

        tokenService.validarConfiguracao();
    }

    @Test
    @DisplayName("Deve validar configuracao com secret, issuer e expiracao seguros")
    void deveValidarConfiguracaoComSecretIssuerEExpiracaoSeguros() {
        assertThat(SECRET).hasSizeGreaterThanOrEqualTo(32);
        assertThat(ISSUER).isNotBlank();
        assertThat(ISSUER).doesNotContain("\"", "'");
        assertThat(EXPIRATION_MINUTES).isGreaterThanOrEqualTo(5L);
    }

    @Test
    @DisplayName("Deve bloquear inicializacao com secret nulo")
    void deveBloquearInicializacaoComSecretNulo() {
        var tokenSecurity = criarTokenSecurity(null, ISSUER, EXPIRATION_MINUTES);

        assertThatThrownBy(tokenSecurity::validarConfiguracao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_SECRET/api.security.token.secret deve ser configurado com no minimo 32 caracteres");
    }

    @Test
    @DisplayName("Deve bloquear inicializacao com secret em branco")
    void deveBloquearInicializacaoComSecretEmBranco() {
        var tokenSecurity = criarTokenSecurity(" ", ISSUER, EXPIRATION_MINUTES);

        assertThatThrownBy(tokenSecurity::validarConfiguracao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_SECRET/api.security.token.secret deve ser configurado com no minimo 32 caracteres");
    }

    @Test
    @DisplayName("Deve bloquear inicializacao com secret fraco")
    void deveBloquearInicializacaoComSecretFraco() {
        var tokenSecurity = criarTokenSecurity("12345678", ISSUER, EXPIRATION_MINUTES);

        assertThatThrownBy(tokenSecurity::validarConfiguracao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_SECRET/api.security.token.secret deve ser configurado com no minimo 32 caracteres");
    }

    @Test
    @DisplayName("Deve bloquear inicializacao com issuer nulo")
    void deveBloquearInicializacaoComIssuerNulo() {
        var tokenSecurity = criarTokenSecurity(SECRET, null, EXPIRATION_MINUTES);

        assertThatThrownBy(tokenSecurity::validarConfiguracao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_ISSUER/api.security.token.issuer deve ser configurado");
    }

    @Test
    @DisplayName("Deve bloquear inicializacao com issuer em branco")
    void deveBloquearInicializacaoComIssuerEmBranco() {
        var tokenSecurity = criarTokenSecurity(SECRET, " ", EXPIRATION_MINUTES);

        assertThatThrownBy(tokenSecurity::validarConfiguracao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_ISSUER/api.security.token.issuer deve ser configurado");
    }

    @Test
    @DisplayName("Deve bloquear inicializacao com issuer contendo aspas duplas")
    void deveBloquearInicializacaoComIssuerContendoAspasDuplas() {
        var tokenSecurity = criarTokenSecurity(SECRET, "\"API futuro\"", EXPIRATION_MINUTES);

        assertThatThrownBy(tokenSecurity::validarConfiguracao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_ISSUER/api.security.token.issuer nao deve conter aspas");
    }

    @Test
    @DisplayName("Deve bloquear inicializacao com issuer contendo aspas simples")
    void deveBloquearInicializacaoComIssuerContendoAspasSimples() {
        var tokenSecurity = criarTokenSecurity(SECRET, "'API futuro'", EXPIRATION_MINUTES);

        assertThatThrownBy(tokenSecurity::validarConfiguracao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_ISSUER/api.security.token.issuer nao deve conter aspas");
    }

    @Test
    @DisplayName("Deve bloquear inicializacao com expiracao nula")
    void deveBloquearInicializacaoComExpiracaoNula() {
        var tokenSecurity = criarTokenSecurity(SECRET, ISSUER, null);

        assertThatThrownBy(tokenSecurity::validarConfiguracao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_EXPIRATION_MINUTES/api.security.token.expiration-minutes deve ser configurado com no minimo 5 minutos");
    }

    @Test
    @DisplayName("Deve bloquear inicializacao com expiracao menor que minimo")
    void deveBloquearInicializacaoComExpiracaoMenorQueMinimo() {
        var tokenSecurity = criarTokenSecurity(SECRET, ISSUER, 4L);

        assertThatThrownBy(tokenSecurity::validarConfiguracao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT_EXPIRATION_MINUTES/api.security.token.expiration-minutes deve ser configurado com no minimo 5 minutos");
    }

    @Test
    @DisplayName("Deve manter issuer externalizado no application properties")
    void deveManterIssuerExternalizadoNoApplicationProperties() throws Exception {
        var properties = carregarProperties("application.properties");

        assertThat(properties.getProperty("api.security.token.issuer")).isEqualTo("${JWT_ISSUER}");
    }

    @Test
    @DisplayName("Deve manter issuer local configuravel no profile dev")
    void deveManterIssuerLocalConfiguravelNoProfileDev() throws Exception {
        var properties = carregarProperties("application-dev.properties");

        assertThat(properties.getProperty("api.security.token.issuer"))
                .isEqualTo("${JWT_ISSUER:erp-api-dev}");
    }

    @Test
    @DisplayName("Deve manter issuer externalizado no profile prod")
    void deveManterIssuerExternalizadoNoProfileProd() throws Exception {
        var properties = carregarProperties("application-prod.properties");

        assertThat(properties.getProperty("api.security.token.issuer")).isEqualTo("${JWT_ISSUER}");
    }

    @Test
    @DisplayName("Deve manter expiracao externalizada no application properties")
    void deveManterExpiracaoExternalizadaNoApplicationProperties() throws Exception {
        var properties = carregarProperties("application.properties");

        assertThat(properties.getProperty("api.security.token.expiration-minutes")).isEqualTo("${JWT_EXPIRATION_MINUTES}");
    }

    @Test
    @DisplayName("Deve manter expiracao local configuravel no profile dev")
    void deveManterExpiracaoLocalConfiguravelNoProfileDev() throws Exception {
        var properties = carregarProperties("application-dev.properties");

        assertThat(properties.getProperty("api.security.token.expiration-minutes"))
                .isEqualTo("${JWT_EXPIRATION_MINUTES:480}");
    }

    @Test
    @DisplayName("Deve manter expiracao externalizada no profile prod")
    void deveManterExpiracaoExternalizadaNoProfileProd() throws Exception {
        var properties = carregarProperties("application-prod.properties");

        assertThat(properties.getProperty("api.security.token.expiration-minutes")).isEqualTo("${JWT_EXPIRATION_MINUTES}");
    }

    @Test
    @DisplayName("Deve gerar token JWT com issuer, subject, id, jti e expiracao")
    void deveGerarTokenJwtComIssuerSubjectIdJtiEExpiracao() {
        var usuario = criarUsuario(1L, "usuario@teste.com");

        var token = tokenService.gerarToken(usuario);

        var jwt = JWT.require(Algorithm.HMAC256(SECRET))
                .withIssuer(ISSUER)
                .build()
                .verify(token);

        assertThat(jwt.getAudience()).containsExactly(AUDIENCE);
        assertThat(jwt.getType()).isEqualTo(TIPO);
        assertThat(jwt.getClaim("origem").asString()).isEqualTo("PLATAFORMA");
        assertThat(jwt.getClaim("tenantId").isMissing()).isTrue();
        assertThat(jwt.getSubject()).isEqualTo("usuario@teste.com");
        assertThat(jwt.getClaim("id").asLong()).isEqualTo(1L);
        assertThat(jwt.getId()).isNotBlank();
        assertThat(jwt.getExpiresAt().toInstant()).isAfter(Instant.now());
    }

    @Test
    @DisplayName("Deve gerar token JWT retornando o jti gerado")
    void deveGerarTokenJwtRetornandoJtiGerado() {
        var usuario = criarUsuario(1L, "usuario@teste.com");

        var tokenGerado = tokenService.gerarTokenComJti(usuario);

        var jwt = JWT.require(Algorithm.HMAC256(SECRET))
                .withIssuer(ISSUER)
                .build()
                .verify(tokenGerado.token());

        assertThat(tokenGerado.token()).isNotBlank();
        assertThat(tokenGerado.jti()).isNotBlank();
        assertThat(jwt.getId()).isEqualTo(tokenGerado.jti());
        assertThat(jwt.getAudience()).containsExactly(AUDIENCE);
        assertThat(jwt.getType()).isEqualTo(TIPO);
        assertThat(jwt.getClaim("origem").asString()).isEqualTo("PLATAFORMA");
        assertThat(jwt.getClaim("tenantId").isMissing()).isTrue();
        assertThat(jwt.getSubject()).isEqualTo("usuario@teste.com");
        assertThat(jwt.getClaim("id").asLong()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Deve gerar tokens com jti diferentes")
    void deveGerarTokensComJtiDiferentes() {
        var usuario = criarUsuario(1L, "usuario@teste.com");

        var primeiroToken = tokenService.gerarTokenComJti(usuario);
        var segundoToken = tokenService.gerarTokenComJti(usuario);

        assertThat(primeiroToken.jti()).isNotBlank();
        assertThat(segundoToken.jti()).isNotBlank();
        assertThat(primeiroToken.jti()).isNotEqualTo(segundoToken.jti());
        assertThat(primeiroToken.token()).isNotEqualTo(segundoToken.token());
    }

    @Test
    @DisplayName("Deve retornar subject de token JWT valido")
    void deveRetornarSubjectDeTokenJwtValido() {
        var token = builderPlataforma(ISSUER, Instant.now().plusSeconds(3600))
                .sign(Algorithm.HMAC256(SECRET));

        var subject = tokenService.getSubject(token);

        assertThat(subject).isEqualTo("usuario@teste.com");
    }

    @Test
    @DisplayName("Deve retornar jti de token JWT valido")
    void deveRetornarJtiDeTokenJwtValido() {
        var token = builderPlataforma(ISSUER, Instant.now().plusSeconds(3600))
                .sign(Algorithm.HMAC256(SECRET));

        var jti = tokenService.getJti(token);

        assertThat(jti).isEqualTo("jti-teste");
    }

    @Test
    @DisplayName("Deve bloquear leitura de jti quando token JWT for invalido")
    void deveBloquearLeituraDeJtiQuandoTokenJwtForInvalido() {
        assertThatThrownBy(() -> tokenService.getJti("token-invalido"))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Token JWT invalido ou expirado.");
    }

    @Test
    @DisplayName("Deve bloquear leitura de jti quando issuer for invalido")
    void deveBloquearLeituraDeJtiQuandoIssuerForInvalido() {
        var token = builderPlataforma("outro-issuer", Instant.now().plusSeconds(3600))
                .sign(Algorithm.HMAC256(SECRET));

        assertThatThrownBy(() -> tokenService.getJti(token))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Token JWT invalido ou expirado.");
    }

    @Test
    @DisplayName("Deve bloquear token JWT invalido")
    void deveBloquearTokenJwtInvalido() {
        assertThatThrownBy(() -> tokenService.getSubject("token-invalido"))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Token JWT invalido ou expirado.");
    }

    @Test
    @DisplayName("Deve bloquear token JWT com issuer invalido")
    void deveBloquearTokenJwtComIssuerInvalido() {
        var token = builderPlataforma("outro-issuer", Instant.now().plusSeconds(3600))
                .sign(Algorithm.HMAC256(SECRET));

        assertThatThrownBy(() -> tokenService.getSubject(token))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Token JWT invalido ou expirado.");
    }

    @Test
    @DisplayName("Deve bloquear token JWT expirado")
    void deveBloquearTokenJwtExpirado() {
        var token = builderPlataforma(ISSUER, Instant.now().minusSeconds(60))
                .sign(Algorithm.HMAC256(SECRET));

        assertThatThrownBy(() -> tokenService.getSubject(token))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Token JWT invalido ou expirado.");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void exigeAudienciaNaConfiguracao(String audiencia) {
        ReflectionTestUtils.setField(tokenService, "audience", audiencia);
        assertThatThrownBy(tokenService::validarConfiguracao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("api.security.token.audience deve ser configurado");
    }

    @Test
    void emiteEValidaIdentidadeEmpresarial() {
        var emissor = criarServicoNoContexto(42L);
        var resultado = emissor.gerarTokenComJti(criarUsuario(7L, "usuario@teste.com"));
        var validado = emissor.validarAccessToken(resultado.token());

        assertThat(validado.usuarioId()).isEqualTo(7L);
        assertThat(validado.origem()).isEqualTo(Origem.TENANT);
        assertThat(validado.tenantId()).isEqualTo(42L);
        assertThat(validado.jti()).isEqualTo(resultado.jti());
    }

    @ParameterizedTest
    @ValueSource(strings = {"aud", "exp", "sub", "jti", "id", "origem"})
    void rejeitaClaimObrigatoriaAusente(String claim) {
        var dados = claimsPlataforma();
        dados.remove(claim);
        rejeitar(tokenService, assinar(dados, TIPO));
    }

    @ParameterizedTest
    @CsvSource({
            "aud, outra-api", "sub, ' '", "jti, ' '", "id, '1'",
            "origem, DESCONHECIDA", "origem, tenant"
    })
    void rejeitaClaimComValorOuTipoInvalido(String claim, String valor) {
        var dados = claimsPlataforma();
        dados.put(claim, valor);
        rejeitar(tokenService, assinar(dados, TIPO));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void rejeitaIdentificadoresNaoPositivos(long id) {
        var dados = claimsPlataforma();
        dados.put("id", id);
        rejeitar(tokenService, assinar(dados, TIPO));

        dados.put("id", 7L);
        dados.put("origem", "TENANT");
        dados.put("tenantId", id);
        rejeitar(criarServicoNoContexto(42L), assinar(dados, TIPO));
    }

    @Test
    void rejeitaTenantAusenteOuDeTipoInvalidoNaOrigemEmpresarial() {
        var dados = claimsPlataforma();
        dados.put("origem", "TENANT");
        var validador = criarServicoNoContexto(42L);
        rejeitar(validador, assinar(dados, TIPO));
        dados.put("tenantId", "42");
        rejeitar(validador, assinar(dados, TIPO));
    }

    @Test
    void preservaIdsAdjacentesAcimaDoLimiteJavascript() {
        var servico = criarServicoNoContexto(9007199254740993L);
        var token = servico.gerarToken(criarUsuario(9007199254740992L, "usuario@teste.com"));
        assertThat(JWT.decode(token).getClaim("id").asString()).isEqualTo("9007199254740992");
        assertThat(JWT.decode(token).getClaim("tenantId").asString()).isEqualTo("9007199254740993");
        var validado = servico.validarAccessToken(token);
        assertThat(validado.usuarioId()).isEqualTo(9007199254740992L);
        assertThat(validado.tenantId()).isEqualTo(9007199254740993L);
        rejeitar(criarServicoNoContexto(9007199254740992L), token);
    }

    @Test
    void rejeitaTenantNaOrigemPlataforma() {
        var dados = claimsPlataforma();
        dados.put("tenantId", 42L);
        rejeitar(tokenService, assinar(dados, TIPO));
    }

    @ParameterizedTest
    @ValueSource(strings = {"JWT", "erp-convite+jwt", "erp-refresh+jwt"})
    void rejeitaTiposDiferentesDeAccessToken(String tipo) {
        rejeitar(tokenService, assinar(claimsPlataforma(), tipo));
    }

    @Test
    void rejeitaTokenLegadoComAssinaturaValida() {
        var dados = claimsPlataforma();
        dados.remove("origem");
        dados.remove("aud");
        rejeitar(tokenService, assinar(dados, "JWT"));
    }

    @Test
    void rejeitaTokenEmOrigemOuTenantDiferente() {
        var empresa = criarServicoNoContexto(42L);
        var outraEmpresa = criarServicoNoContexto(43L);
        var usuario = criarUsuario(7L, "usuario@teste.com");
        var jwtEmpresa = empresa.gerarToken(usuario);
        rejeitar(tokenService, jwtEmpresa);
        rejeitar(outraEmpresa, jwtEmpresa);
        rejeitar(empresa, tokenService.gerarToken(usuario));
    }

    @Test
    void rejeitaTokenAssinadoComOutraChave() {
        var jwt = builderPlataforma(ISSUER, Instant.now().plusSeconds(60))
                .sign(Algorithm.HMAC256(SECRET + "-diferente"));
        rejeitar(tokenService, jwt);
    }

    private TokenSecurity criarServicoNoContexto(Long tenantId) {
        var tenant = new ContextoTenant();
        var origem = new ContextoOrigemPersistencia(tenant);
        tenant.definir(tenantId);
        origem.definirTenant();
        var service = configurar(new TokenSecurity(origem, tenant), SECRET, ISSUER, EXPIRATION_MINUTES);
        service.validarConfiguracao();
        return service;
    }

    private static Map<String, Object> claimsPlataforma() {
        return new HashMap<>(Map.of(
                "iss", ISSUER, "aud", AUDIENCE, "sub", "usuario@teste.com",
                "id", 7L, "origem", "PLATAFORMA", "jti", "jti-teste",
                "exp", Instant.now().plusSeconds(3600).getEpochSecond()
        ));
    }

    private static String assinar(Map<String, Object> dados, String tipo) {
        return JWT.create().withHeader(Map.of("typ", tipo)).withPayload(dados)
                .sign(Algorithm.HMAC256(SECRET));
    }

    private static JWTCreator.Builder builderPlataforma(String issuer, Instant expiraEm) {
        return JWT.create().withHeader(Map.of("typ", TIPO))
                .withIssuer(issuer).withAudience(AUDIENCE).withSubject("usuario@teste.com")
                .withClaim("id", 1L).withClaim("origem", "PLATAFORMA")
                .withJWTId("jti-teste").withExpiresAt(expiraEm);
    }

    private static void rejeitar(TokenSecurity service, String jwt) {
        assertThatThrownBy(() -> service.validarAccessToken(jwt))
                .isInstanceOf(AccessTokenException.class)
                .hasMessage("Token JWT invalido ou expirado.")
                .hasNoCause();
    }

    private TokenSecurity criarTokenSecurity(
            String secret,
            String issuer,
            Long expirationMinutes
    ) {
        var tenant = new ContextoTenant();
        var origem = new ContextoOrigemPersistencia(tenant);
        origem.definirPlataforma();
        return configurar(new TokenSecurity(origem, tenant), secret, issuer, expirationMinutes);
    }

    private TokenSecurity configurar(
            TokenSecurity tokenSecurity, String secret, String issuer, Long expirationMinutes
    ) {
        ReflectionTestUtils.setField(tokenSecurity, "audience", AUDIENCE);
        ReflectionTestUtils.setField(tokenSecurity, "secret", secret);
        ReflectionTestUtils.setField(tokenSecurity, "issuer", issuer);
        ReflectionTestUtils.setField(tokenSecurity, "expirationMinutes", expirationMinutes);

        return tokenSecurity;
    }

    private Properties carregarProperties(String arquivo) throws Exception {
        var properties = new Properties();
        var resource = new ClassPathResource(arquivo);

        try (var inputStream = resource.getInputStream()) {
            properties.load(inputStream);
        }

        return properties;
    }

    private UsuarioModel criarUsuario(Long id, String email) {
        var usuario = new UsuarioModel(new UsuarioRecord(email, "Senha@123"), "senha-criptografada");
        ReflectionTestUtils.setField(usuario, "id", id);
        return usuario;
    }
}