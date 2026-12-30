package com.empresa.erp.core.exception;

import java.util.List;
import java.util.Set;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import jakarta.persistence.EntityNotFoundException;

@RestControllerAdvice
public class TratarErros {

    private static final Set<String> MENSAGENS_REFRESH = Set.of(
            "Sessão web inválida.", "Refresh token expirado ou revogado.", "Refresh token invalido.");
    private static final Set<String> MENSAGENS_SSO = Set.of(
            "Autenticacao externa indisponivel.", "Identidade externa nao autorizada.",
            "Credencial externa invalida ou nao autorizada.", "Token SSO invalido");

    private static String mensagemPublica(String mensagem, Set<String> permitidas) {
        return mensagem != null && permitidas.contains(mensagem) ? mensagem : "Falha na autenticacao";
    }

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ErroResponse> tratarErro404() {
        return ResponseEntity.status(
                HttpStatus.NOT_FOUND
        ).body(
                new ErroResponse(
                        404,
                        "NAO_ENCONTRADO",
                        "Recurso nao encontrado"
                )
        );
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErroResponse> tratarErroRecursoNaoEncontrado() {
        return ResponseEntity.status(
                HttpStatus.NOT_FOUND
        ).body(
                new ErroResponse(
                        404,
                        "NAO_ENCONTRADO",
                        "Recurso nao encontrado"
                )
        );
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErroValidacaoResponse>
            tratarErro400(
                    MethodArgumentNotValidException exception
            ) {
        List<DadosErroValidacao> campos =
                exception.getFieldErrors()
                        .stream()
                        .map(DadosErroValidacao::new)
                        .toList();

        return ResponseEntity.badRequest()
                .body(
                        new ErroValidacaoResponse(
                                400,
                                "VALIDACAO",
                                "Dados invalidos",
                                campos
                        )
                );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErroResponse>
            tratarErro400(
                    HttpMessageNotReadableException exception
            ) {
        return ResponseEntity.badRequest()
                .body(
                        new ErroResponse(
                                400,
                                "REQUISICAO_INVALIDA",
                                "Corpo da requisicao invalido"
                        )
                );
    }

    /**
     * Retorna HTTP 400 quando um parâmetro obrigatório não é informado.
     *
     * @return Resposta de erro no formato padrão do ERP.
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErroResponse> tratarParametroObrigatorioAusente() {
        return ResponseEntity.badRequest()
                .body(
                        new ErroResponse(
                                400,
                                "REQUISICAO_INVALIDA",
                                "Parametro obrigatorio nao informado"
                        )
                );
    }

    /**
     * Retorna HTTP 400 quando um parâmetro não pode ser convertido.
     *
     * @return Resposta de erro no formato padrão do ERP.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErroResponse> tratarParametroInvalido() {
        return ResponseEntity.badRequest().body(
                new ErroResponse(400, "REQUISICAO_INVALIDA", "Parametro da requisicao invalido."));
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErroResponse> tratarValidacaoDeMetodo(HandlerMethodValidationException exception) {
        if (exception.isForReturnValue()) {
            return tratarErro500(exception);
        }
        return tratarParametroInvalido();
    }

    @ExceptionHandler(ValidacaoException.class)
    public ResponseEntity<ErroResponse>
            tratarErroRegraDeNegocio(
                    ValidacaoException exception
            ) {
        return ResponseEntity.badRequest()
                .body(
                        new ErroResponse(
                                400,
                                "REGRA_DE_NEGOCIO",
                                exception.getMessage()
                        )
                );
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErroResponse>
            tratarErroConflitoIntegridade() {
        return ResponseEntity.status(
                HttpStatus.CONFLICT
        ).body(
                new ErroResponse(
                        409,
                        "CONFLITO",
                        "A operacao conflita "
                                + "com dados existentes"
                )
        );
    }

    @ExceptionHandler(RefreshTokenException.class)
    public ResponseEntity<ErroResponse>
            tratarErroRefreshToken(
                    RefreshTokenException exception
            ) {
        return ResponseEntity.status(
                HttpStatus.UNAUTHORIZED
        ).body(
                new ErroResponse(
                        401,
                        "REFRESH_TOKEN_INVALIDO",
                        mensagemPublica(exception.getMessage(), MENSAGENS_REFRESH)
                )
        );
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErroResponse>
            tratarErroBadCredentials() {
        return ResponseEntity.status(
                HttpStatus.UNAUTHORIZED
        ).body(
                new ErroResponse(
                        401,
                        "NAO_AUTENTICADO",
                        "Credenciais invalidas"
                )
        );
    }

    @ExceptionHandler(org.springframework.security.authentication.AuthenticationServiceException.class)
    public ResponseEntity<ErroResponse> tratarAutenticacaoIndisponivel() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ErroResponse(503, "AUTENTICACAO_INDISPONIVEL", "Autenticacao temporariamente indisponivel"));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ErroResponse>
            tratarErroAuthentication() {
        return ResponseEntity.status(
                HttpStatus.UNAUTHORIZED
        ).body(
                new ErroResponse(
                        401,
                        "NAO_AUTENTICADO",
                        "Falha na autenticacao"
                )
        );
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErroResponse>
            tratarErroAcessoNegado() {
        return ResponseEntity.status(
                HttpStatus.FORBIDDEN
        ).body(
                new ErroResponse(
                        403,
                        "ACESSO_NEGADO",
                        "Acesso negado"
                )
        );
    }

    @ExceptionHandler(SsoAuthenticationException.class)
    public ResponseEntity<ErroResponse>
            tratarErroSsoAuthentication(
                    SsoAuthenticationException exception
            ) {
        return ResponseEntity.status(
                HttpStatus.UNAUTHORIZED
        ).body(
                new ErroResponse(
                        401,
                        "SSO_INVALIDO",
                        mensagemPublica(exception.getMessage(), MENSAGENS_SSO)
                )
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErroResponse>
            tratarErro500(
                    Exception exception
            ) {
        return ResponseEntity.status(
                HttpStatus.INTERNAL_SERVER_ERROR
        ).body(
                new ErroResponse(
                        500,
                        "ERRO_INTERNO",
                        "Erro interno do servidor"
                )
        );
    }

    private record ErroResponse(
            int status,
            String erro,
            String mensagem
    ) {
    }

    private record ErroValidacaoResponse(
            int status,
            String erro,
            String mensagem,
            List<DadosErroValidacao> campos
    ) {
    }

    private record DadosErroValidacao(
            String campo,
            String mensagem
    ) {

        public DadosErroValidacao(
                FieldError erro
        ) {
            this(
                    erro.getField(),
                    erro.getField().toLowerCase(java.util.Locale.ROOT)
                            .matches(".*(senha|password|token|segredo|secret|credencial|email|e_mail|cpf).*")
                            ? "Valor invalido" : erro.getDefaultMessage()
            );
        }
    }
}
