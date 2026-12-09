package com.empresa.erp.domain.acesso.usuarioLoginTentativa.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.plataforma.acesso.usuarioLoginTentativa.repository.UsuarioLoginTentativaPlataformaRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.model.UsuarioLoginTentativaModel;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.repository.UsuarioLoginTentativaRepository;
import com.empresa.erp.domain.base.model.StatusEnum;

class UsuarioLoginTentativaServiceTest {

    private UsuarioLoginTentativaRepository repository;
    private final UsuarioLoginTentativaPlataformaRepository repositoryPlataforma =
            mock(UsuarioLoginTentativaPlataformaRepository.class);
    private final PlatformTransactionManager transacaoTenant = mock(PlatformTransactionManager.class);
    private final PlatformTransactionManager transacaoPlataforma = mock(PlatformTransactionManager.class);
    private final EntityManager entityManagerTenant = mock(EntityManager.class);
    private final EntityManager entityManagerPlataforma = mock(EntityManager.class);
    private UsuarioLoginTentativaService service;

    @BeforeEach
    void setUp() {
        repository = mock(UsuarioLoginTentativaRepository.class);
        when(transacaoPlataforma.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(chamada -> new SimpleTransactionStatus());
        when(transacaoTenant.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(chamada -> new SimpleTransactionStatus());

        var tenant = new ContextoTenant();
        tenant.definir(9L);
        var origem = new ContextoOrigemPersistencia(tenant);
        origem.definirTenant();
        configurarServico(origem);
    }

    @Test
    @DisplayName("Deve validar configuracao correta")
    void deveValidarConfiguracaoCorreta() {
        service.validarConfiguracao();
    }

    @Test
    @DisplayName("Deve bloquear configuracao com limite de falhas menor que minimo")
    void deveBloquearConfiguracaoComLimiteDeFalhasMenorQueMinimo() {
        ReflectionTestUtils.setField(service, "maxFailedAttempts", 2);

        assertThatThrownBy(() -> service.validarConfiguracao())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("app.security.login.max-failed-attempts deve ser configurado com no minimo 3");
    }

    @Test
    @DisplayName("Deve bloquear configuracao com minutos de bloqueio menor que minimo")
    void deveBloquearConfiguracaoComMinutosDeBloqueioMenorQueMinimo() {
        ReflectionTestUtils.setField(service, "lockMinutes", 0);

        assertThatThrownBy(() -> service.validarConfiguracao())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("app.security.login.lock-minutes deve ser configurado com no minimo 1");
    }

    @Test
    @DisplayName("Deve permitir login quando nao houver tentativa registrada")
    void devePermitirLoginQuandoNaoHouverTentativaRegistrada() {
        when(repository.findByEmailIgnoreCaseAndStatus("usuario@teste.com", StatusEnum.ATIVO))
                .thenReturn(Optional.empty());

        service.validarLoginPermitido("Usuario@Teste.com");

        verify(repository).findByEmailIgnoreCaseAndStatus("usuario@teste.com", StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Deve permitir login quando tentativa nao estiver bloqueada")
    void devePermitirLoginQuandoTentativaNaoEstiverBloqueada() {
        var tentativa = new UsuarioLoginTentativaModel("usuario@teste.com");

        when(repository.findByEmailIgnoreCaseAndStatus("usuario@teste.com", StatusEnum.ATIVO))
                .thenReturn(Optional.of(tentativa));

        service.validarLoginPermitido("usuario@teste.com");

        verify(repository).findByEmailIgnoreCaseAndStatus("usuario@teste.com", StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Deve bloquear login quando tentativa estiver bloqueada")
    void deveBloquearLoginQuandoTentativaEstiverBloqueada() {
        var tentativa = new UsuarioLoginTentativaModel(
                1L,
                "usuario@teste.com",
                5,
                LocalDateTime.now(),
                LocalDateTime.now().plusMinutes(15),
                StatusEnum.ATIVO
        );

        when(repository.findByEmailIgnoreCaseAndStatus("usuario@teste.com", StatusEnum.ATIVO))
                .thenReturn(Optional.of(tentativa));

        assertThatThrownBy(() -> service.validarLoginPermitido("usuario@teste.com"))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Login temporariamente bloqueado. Tente novamente mais tarde.");

        verify(repository).findByEmailIgnoreCaseAndStatus("usuario@teste.com", StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Deve ignorar validacao quando email nao for informado")
    void deveIgnorarValidacaoQuandoEmailNaoForInformado() {
        service.validarLoginPermitido(null);
        service.validarLoginPermitido(" ");

        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("Deve registrar primeira falha criando tentativa")
    void deveRegistrarPrimeiraFalhaCriandoTentativa() {
        var tentativa = new UsuarioLoginTentativaModel("usuario@teste.com");
        var insercao = prepararInsercao(entityManagerTenant);
        configurarContador(entityManagerTenant, tentativa);

        service.registrarFalha("Usuario@Teste.com");

        verify(insercao).setParameter("email", "usuario@teste.com");
        verify(insercao).executeUpdate();
        assertThat(tentativa.getEmail()).isEqualTo("usuario@teste.com");
        assertThat(tentativa.getQuantidadeFalhas()).isEqualTo(1);
        assertThat(tentativa.getUltimaFalhaEm()).isNotNull();
        assertThat(tentativa.getBloqueadoAte()).isNull();
        assertThat(tentativa.getStatus()).isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Deve registrar falha em tentativa existente")
    void deveRegistrarFalhaEmTentativaExistente() {
        var tentativa = new UsuarioLoginTentativaModel("usuario@teste.com");
        tentativa.registrarFalha(5, 15);

        configurarContador(entityManagerTenant, tentativa);

        prepararInsercao(entityManagerTenant);
        service.registrarFalha("usuario@teste.com");

        assertThat(tentativa.getQuantidadeFalhas()).isEqualTo(2);
        assertThat(tentativa.getUltimaFalhaEm()).isNotNull();
        assertThat(tentativa.getBloqueadoAte()).isNull();
    }

    @Test
    @DisplayName("Deve bloquear tentativa ao atingir limite de falhas")
    void deveBloquearTentativaAoAtingirLimiteDeFalhas() {
        var tentativa = new UsuarioLoginTentativaModel("usuario@teste.com");

        tentativa.registrarFalha(5, 15);
        tentativa.registrarFalha(5, 15);
        tentativa.registrarFalha(5, 15);
        tentativa.registrarFalha(5, 15);

        configurarContador(entityManagerTenant, tentativa);

        prepararInsercao(entityManagerTenant);
        service.registrarFalha("usuario@teste.com");

        assertThat(tentativa.getQuantidadeFalhas()).isEqualTo(5);
        assertThat(tentativa.getBloqueadoAte()).isAfter(LocalDateTime.now());
    }

    @Test
    @DisplayName("Deve ignorar registro de falha quando email nao for informado")
    void deveIgnorarRegistroDeFalhaQuandoEmailNaoForInformado() {
        service.registrarFalha(null);
        service.registrarFalha(" ");

        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("Deve limpar falhas ao registrar sucesso")
    void deveLimparFalhasAoRegistrarSucesso() {
        var tentativa = new UsuarioLoginTentativaModel("usuario@teste.com");
        tentativa.registrarFalha(5, 15);
        tentativa.registrarFalha(5, 15);

        configurarContador(entityManagerTenant, tentativa);

        service.registrarSucesso("usuario@teste.com");

        assertThat(tentativa.getQuantidadeFalhas()).isZero();
        assertThat(tentativa.getUltimaFalhaEm()).isNull();
        assertThat(tentativa.getBloqueadoAte()).isNull();
    }

    @Test
    @DisplayName("Deve ignorar sucesso quando tentativa nao existir")
    void deveIgnorarSucessoQuandoTentativaNaoExistir() {
        configurarContador(entityManagerTenant, null);

        service.registrarSucesso("usuario@teste.com");

        verifyNoInteractions(repository, repositoryPlataforma, entityManagerPlataforma);
    }

    @Test
    @DisplayName("Deve ignorar registro de sucesso quando email nao for informado")
    void deveIgnorarRegistroDeSucessoQuandoEmailNaoForInformado() {
        service.registrarSucesso(null);
        service.registrarSucesso(" ");

        verifyNoInteractions(repository);
    }

    @Test
    void mantemContadoresIndependentesParaOMesmoEmail() {
        var central = new UsuarioLoginTentativaModel("usuario@teste.com");
        var empresarial = new UsuarioLoginTentativaModel("usuario@teste.com");

        configurarContador(entityManagerTenant, empresarial);
        prepararInsercao(entityManagerTenant);
        service.registrarFalha("Usuario@Teste.com");
        assertThat(central.getQuantidadeFalhas()).isZero();
        assertThat(empresarial.getQuantidadeFalhas()).isEqualTo(1);
        verify(transacaoTenant).getTransaction(argThat(definicao -> !definicao.isReadOnly()));
        verifyNoInteractions(transacaoPlataforma, repositoryPlataforma, entityManagerPlataforma);

        var origem = new ContextoOrigemPersistencia(new ContextoTenant());
        origem.definirPlataforma();
        configurarServico(origem);
        configurarContador(entityManagerPlataforma, central);
        prepararInsercao(entityManagerPlataforma);
        service.registrarFalha("usuario@teste.com");
        when(repositoryPlataforma.findByEmailIgnoreCaseAndStatus("usuario@teste.com", StatusEnum.ATIVO))
                .thenReturn(Optional.of(central));
        service.validarLoginPermitido("usuario@teste.com");

        assertThat(central.getQuantidadeFalhas()).isEqualTo(1);
        assertThat(empresarial.getQuantidadeFalhas()).isEqualTo(1);
        verify(transacaoPlataforma).getTransaction(argThat(definicao -> !definicao.isReadOnly()));
        verify(transacaoPlataforma).getTransaction(argThat(definicao -> definicao.isReadOnly()));
        verify(repositoryPlataforma).findByEmailIgnoreCaseAndStatus("usuario@teste.com", StatusEnum.ATIVO);
        verifyNoInteractions(repository);
    }

    @Test
    void rejeitaContextoAusenteOuInconsistenteAntesDaPersistencia() {
        var tenant = new ContextoTenant();
        var origem = new ContextoOrigemPersistencia(tenant);
        configurarServico(origem);

        assertThatThrownBy(() -> service.validarLoginPermitido("usuario@teste.com"))
                .isInstanceOf(ValidacaoException.class);

        origem.definirPlataforma();
        tenant.definir(9L);
        assertThatThrownBy(() -> service.registrarFalha("usuario@teste.com"))
                .isInstanceOf(ValidacaoException.class);
        assertThatThrownBy(() -> service.registrarSucesso("usuario@teste.com"))
                .isInstanceOf(ValidacaoException.class);

        verifyNoInteractions(repository, repositoryPlataforma, entityManagerTenant, entityManagerPlataforma,
                transacaoTenant, transacaoPlataforma);
    }

    @Test
    void reavaliaBloqueioAntesDeLimparContador() {
        var tentativa = new UsuarioLoginTentativaModel("usuario@teste.com");
        when(repository.findByEmailIgnoreCaseAndStatus("usuario@teste.com", StatusEnum.ATIVO))
                .thenReturn(Optional.of(tentativa));
        service.validarLoginPermitido("usuario@teste.com");

        for (int falha = 0; falha < 5; falha++) {
            tentativa.registrarFalha(5, 15);
        }
        configurarContador(entityManagerTenant, tentativa);

        assertThatThrownBy(() -> service.registrarSucesso("usuario@teste.com"))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Login temporariamente bloqueado. Tente novamente mais tarde.");
        assertThat(tentativa.getQuantidadeFalhas()).isEqualTo(5);
        assertThat(tentativa.estaBloqueado()).isTrue();
    }

    private void configurarServico(ContextoOrigemPersistencia origem) {
        service = new UsuarioLoginTentativaService(
                repository, repositoryPlataforma, origem, transacaoPlataforma, transacaoTenant
        );
        ReflectionTestUtils.setField(service, "entityManagerPlataforma", entityManagerPlataforma);
        ReflectionTestUtils.setField(service, "entityManagerTenant", entityManagerTenant);
        ReflectionTestUtils.setField(service, "maxFailedAttempts", 5);
        ReflectionTestUtils.setField(service, "lockMinutes", 15);
    }

    private static Query prepararInsercao(EntityManager entityManager) {
        var query = mock(Query.class, RETURNS_SELF);
        when(entityManager.createNativeQuery(contains("ON DUPLICATE KEY UPDATE"))).thenReturn(query);
        return query;
    }

    @SuppressWarnings("unchecked")
    private static void configurarContador(EntityManager entityManager, UsuarioLoginTentativaModel tentativa) {
        TypedQuery<UsuarioLoginTentativaModel> query = mock(TypedQuery.class, RETURNS_SELF);
        when(entityManager.createQuery(contains("tentativa.email = :email"),
                eq(UsuarioLoginTentativaModel.class))).thenReturn(query);
        when(query.getSingleResultOrNull()).thenReturn(tentativa);
    }
    @Test
    void consomeReservaUmaVezEPreservaIsolamentoDaUnidade() {
        var tenant = new ContextoTenant();
        tenant.definir(9L);
        var origem = new ContextoOrigemPersistencia(tenant);
        origem.definirTenant();
        configurarServico(origem);
        ReflectionTestUtils.setField(service, "contextoTenant", tenant);
        ReflectionTestUtils.setField(service, "vigenciaReservaMs", 30000);
        var chave = java.util.UUID.randomUUID();
        var sucesso = UsuarioLoginTentativaRepository.ResultadoTentativa.SUCESSO;
        when(repository.reservarTentativa("usuario@teste.com", 5, 30000)).thenReturn(Optional.of(chave));
        when(repository.consumirTentativa("usuario@teste.com", chave, sucesso, 5, 15)).thenReturn(true, false);

        var reserva = service.reservar("Usuario@Teste.com");
        service.confirmarSucesso(reserva);
        assertThatThrownBy(() -> service.confirmarSucesso(reserva))
                .isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
        verifyNoInteractions(repositoryPlataforma, transacaoPlataforma, transacaoTenant);
    }

    @Test
    void separaExpiracaoDeCredenciaisInvalidasELiberaReservaOperacional() {
        var origem = new ContextoOrigemPersistencia(new ContextoTenant());
        origem.definirPlataforma();
        configurarServico(origem);
        ReflectionTestUtils.setField(service, "vigenciaReservaMs", 30000);
        var chave = java.util.UUID.randomUUID();
        when(repositoryPlataforma.reservarTentativa("usuario@teste.com", 5, 30000))
                .thenReturn(Optional.empty(), Optional.of(chave));
        assertThatThrownBy(() -> service.reservar("usuario@teste.com"))
                .isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
        service.liberarReserva(service.reservar("usuario@teste.com"));
        verify(repositoryPlataforma).consumirTentativa("usuario@teste.com", chave,
                UsuarioLoginTentativaRepository.ResultadoTentativa.ABANDONADA, 5, 15);
        service.limparReservasVencidasPlataforma();
        verify(repositoryPlataforma).excluirLoteReservasVencidas();
        verifyNoInteractions(repository, transacaoTenant);
    }

}