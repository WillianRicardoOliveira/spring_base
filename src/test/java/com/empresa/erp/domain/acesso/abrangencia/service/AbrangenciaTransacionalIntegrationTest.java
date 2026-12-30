package com.empresa.erp.domain.acesso.abrangencia.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.model.UsuarioOrganizacaoModel;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.repository.UsuarioOrganizacaoRepository;
import com.empresa.erp.domain.acesso.validacao.service.AcessoOperacionalService;
import com.empresa.erp.domain.base.model.StatusEnum;

@org.junit.jupiter.api.Tag("integracao-interna")
class AbrangenciaTransacionalIntegrationTest {

    @Test
    void deveRegistrarProxiesTransacionaisDasAbrangencias() {
        try (var contexto = criarContexto()) {
            assertThat(AopUtils.isAopProxy(
                    contexto.getBean(
                            ValidadorAcessoAbrangenciaOrganizacao.class
                    )
            )).isTrue();

            assertThat(AopUtils.isAopProxy(
                    contexto.getBean(
                            ValidadorAcessoAbrangenciaEmpresa.class
                    )
            )).isTrue();

            assertThat(AopUtils.isAopProxy(
                    contexto.getBean(
                            ResolvedorHerancaAbrangenciaOrganizacao.class
                    )
            )).isTrue();

            assertThat(AopUtils.isAopProxy(
                    contexto.getBean(
                            ResolvedorHerancaAbrangenciaEmpresa.class
                    )
            )).isTrue();
        }
    }

    @Test
    void deveValidarAcessoOrganizacaoEmTransacaoDeLeituraDoTenant() {
        try (var contexto = criarContexto()) {
            var transacaoTenant = contexto.getBean(
                    "tenantTransactionManager",
                    PlatformTransactionManager.class
            );

            var transacaoPlataforma = contexto.getBean(
                    "plataformaTransactionManager",
                    PlatformTransactionManager.class
            );

            var usuarioLogadoService =
                    contexto.getBean(UsuarioLogadoService.class);

            var validacaoAbrangenciaService =
                    obterValidacaoAbrangenciaService(contexto);

            var usuarioOrganizacaoRepository =
                    contexto.getBean(UsuarioOrganizacaoRepository.class);

            var validador = contexto.getBean(
                    ValidadorAcessoAbrangenciaOrganizacao.class
            );

            Long idUsuario = 1L;
            Long idOrganizacao = 2L;

            var referencia = new ReferenciaAbrangencia(
                    idOrganizacao,
                    "ORGANIZACAO",
                    idOrganizacao
            );

            configurarTransacaoTenant(transacaoTenant);

            when(usuarioLogadoService.getId())
                    .thenReturn(idUsuario);

            var vinculo = mock(UsuarioOrganizacaoModel.class);

            when(usuarioOrganizacaoRepository
                    .findByUsuarioIdAndOrganizacaoIdAndStatusAndUsuarioStatus(
                            idUsuario,
                            idOrganizacao,
                            StatusEnum.ATIVO,
                            StatusEnum.ATIVO
                    ))
                    .thenReturn(Optional.of(vinculo));

            validador.validarAcesso(referencia);

            String nomeTransacao =
                    ValidadorAcessoAbrangenciaOrganizacao.class.getName()
                            + ".validarAcesso";

            verificarTransacaoLeituraTenant(
                    transacaoTenant,
                    nomeTransacao
            );

            verify(validacaoAbrangenciaService)
                    .validarAlvoNoContexto(referencia);

            verify(usuarioOrganizacaoRepository)
                    .findByUsuarioIdAndOrganizacaoIdAndStatusAndUsuarioStatus(
                            idUsuario,
                            idOrganizacao,
                            StatusEnum.ATIVO,
                            StatusEnum.ATIVO
                    );

            verifyNoInteractions(transacaoPlataforma);
        }
    }

    @Test
    void deveValidarAcessoEmpresaEmTransacaoDeLeituraDoTenant() {
        try (var contexto = criarContexto()) {
            var transacaoTenant = contexto.getBean(
                    "tenantTransactionManager",
                    PlatformTransactionManager.class
            );

            var transacaoPlataforma = contexto.getBean(
                    "plataformaTransactionManager",
                    PlatformTransactionManager.class
            );

            var validacaoAbrangenciaService =
                    obterValidacaoAbrangenciaService(contexto);

            AcessoOperacionalService acessoOperacionalService =
                    AopTestUtils.getUltimateTargetObject(
                            contexto.getBean(
                                    AcessoOperacionalService.class
                            )
                    );

            var validador = contexto.getBean(
                    ValidadorAcessoAbrangenciaEmpresa.class
            );

            Long idOrganizacao = 2L;
            Long idEmpresa = 3L;

            var referencia = new ReferenciaAbrangencia(
                    idOrganizacao,
                    "EMPRESA",
                    idEmpresa
            );

            configurarTransacaoTenant(transacaoTenant);

            validador.validarAcesso(referencia);

            String nomeTransacao =
                    ValidadorAcessoAbrangenciaEmpresa.class.getName()
                            + ".validarAcesso";

            verificarTransacaoLeituraTenant(
                    transacaoTenant,
                    nomeTransacao
            );

            verify(validacaoAbrangenciaService)
                    .validarAlvoNoContexto(referencia);

            verify(acessoOperacionalService)
                    .validarEmpresa(idEmpresa);

            verifyNoInteractions(transacaoPlataforma);
        }
    }

    @Test
    void deveResolverHerancaOrganizacaoEmTransacaoDeLeituraDoTenant() {
        try (var contexto = criarContexto()) {
            var transacaoTenant = contexto.getBean(
                    "tenantTransactionManager",
                    PlatformTransactionManager.class
            );

            var transacaoPlataforma = contexto.getBean(
                    "plataformaTransactionManager",
                    PlatformTransactionManager.class
            );

            var validacaoAbrangenciaService =
                    obterValidacaoAbrangenciaService(contexto);

            var resolvedor = contexto.getBean(
                    ResolvedorHerancaAbrangenciaOrganizacao.class
            );

            Long idOrganizacao = 2L;

            var referencia = new ReferenciaAbrangencia(
                    idOrganizacao,
                    "ORGANIZACAO",
                    idOrganizacao
            );

            configurarTransacaoTenant(transacaoTenant);

            var abrangencias = resolvedor.resolver(referencia);

            assertThat(abrangencias)
                    .containsExactly(referencia);

            String nomeTransacao =
                    ResolvedorHerancaAbrangenciaOrganizacao.class.getName()
                            + ".resolver";

            verificarTransacaoLeituraTenant(
                    transacaoTenant,
                    nomeTransacao
            );

            verify(validacaoAbrangenciaService)
                    .validarAlvoNoContexto(referencia);

            verifyNoInteractions(transacaoPlataforma);
        }
    }

    @Test
    void deveResolverHerancaEmpresaEmTransacaoDeLeituraDoTenant() {
        try (var contexto = criarContexto()) {
            var transacaoTenant = contexto.getBean(
                    "tenantTransactionManager",
                    PlatformTransactionManager.class
            );

            var transacaoPlataforma = contexto.getBean(
                    "plataformaTransactionManager",
                    PlatformTransactionManager.class
            );

            var validacaoAbrangenciaService =
                    obterValidacaoAbrangenciaService(contexto);

            var resolvedor = contexto.getBean(
                    ResolvedorHerancaAbrangenciaEmpresa.class
            );

            Long idOrganizacao = 2L;
            Long idEmpresa = 3L;

            var empresa = new ReferenciaAbrangencia(
                    idOrganizacao,
                    "EMPRESA",
                    idEmpresa
            );

            var organizacao = new ReferenciaAbrangencia(
                    idOrganizacao,
                    "ORGANIZACAO",
                    idOrganizacao
            );

            configurarTransacaoTenant(transacaoTenant);

            var abrangencias = resolvedor.resolver(empresa);

            assertThat(abrangencias)
                    .containsExactlyInAnyOrder(
                            empresa,
                            organizacao
                    );

            String nomeTransacao =
                    ResolvedorHerancaAbrangenciaEmpresa.class.getName()
                            + ".resolver";

            verificarTransacaoLeituraTenant(
                    transacaoTenant,
                    nomeTransacao
            );

            verify(validacaoAbrangenciaService)
                    .validarAlvoNoContexto(empresa);

            verifyNoInteractions(transacaoPlataforma);
        }
    }

    private static AnnotationConfigApplicationContext criarContexto() {
        return new AnnotationConfigApplicationContext(
                Configuracao.class
        );
    }

    private static ValidacaoAbrangenciaService
            obterValidacaoAbrangenciaService(
                    AnnotationConfigApplicationContext contexto
            ) {
        return AopTestUtils.getUltimateTargetObject(
                contexto.getBean(
                        ValidacaoAbrangenciaService.class
                )
        );
    }

    private static void configurarTransacaoTenant(
            PlatformTransactionManager transacaoTenant
    ) {
        when(transacaoTenant.getTransaction(
                any(TransactionDefinition.class)
        )).thenAnswer(
                chamada -> new SimpleTransactionStatus()
        );
    }

    private static void verificarTransacaoLeituraTenant(
            PlatformTransactionManager transacaoTenant,
            String nomeTransacao
    ) {
        verify(transacaoTenant).getTransaction(
                argThat(definicao ->
                        definicao != null
                                && definicao.isReadOnly()
                                && nomeTransacao.equals(
                                        definicao.getName()
                                )
                )
        );
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    @Import({
            ValidadorAcessoAbrangenciaOrganizacao.class,
            ValidadorAcessoAbrangenciaEmpresa.class,
            ResolvedorHerancaAbrangenciaOrganizacao.class,
            ResolvedorHerancaAbrangenciaEmpresa.class
    })
    static class Configuracao {

        @Bean
        PlatformTransactionManager tenantTransactionManager() {
            return mock(PlatformTransactionManager.class);
        }

        @Bean
        PlatformTransactionManager plataformaTransactionManager() {
            return mock(PlatformTransactionManager.class);
        }

        @Bean
        UsuarioLogadoService usuarioLogadoService() {
            return mock(UsuarioLogadoService.class);
        }

        @Bean
        ValidacaoAbrangenciaService validacaoAbrangenciaService() {
            return mock(ValidacaoAbrangenciaService.class);
        }

        @Bean
        AcessoOperacionalService acessoOperacionalService() {
            return mock(AcessoOperacionalService.class);
        }

        @Bean
        UsuarioOrganizacaoRepository usuarioOrganizacaoRepository() {
            return mock(UsuarioOrganizacaoRepository.class);
        }
    }
}
