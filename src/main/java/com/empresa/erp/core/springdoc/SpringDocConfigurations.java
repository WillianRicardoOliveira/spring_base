package com.empresa.erp.core.springdoc;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.core.contrato.ContratoIdentificadores;
import org.springdoc.core.customizers.OperationCustomizer;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;

@Configuration
public class SpringDocConfigurations {

    @Bean
    OperationCustomizer identificadoresTextuais() {
        return (operacao, metodo) -> {
            if (operacao.getParameters() != null) {
                for (var parametro : operacao.getParameters()) {
                    if (parametro.getName() != null && (ContratoIdentificadores.PARAMETROS.contains(parametro.getName())
                            || "X-Organizacao-Id".equalsIgnoreCase(parametro.getName()))) {
                        parametro.setSchema(new StringSchema().pattern(IdentificadorJson.PADRAO));
                    }
                }
            }
            operacao.addParametersItem(new HeaderParameter().name(IdentificadorJson.CABECALHO)
                    .required(true).schema(new StringSchema()._default("2").pattern("^2$")));
            return operacao;
        };
    }

    @Bean
    OpenAPI customOpenAPI() {
        return new OpenAPI()
                .components(
                        new Components()
                                .addSecuritySchemes(
                                        "bearer-key",
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.HTTP)
                                                .scheme("bearer")
                                                .bearerFormat("JWT")
                                )
                )
                .info(
                        new Info()
                                .title("ERP API")
                                .description("IDs em texto decimal positivo até 9223372036854775807. Sem X-ERP-Contrato, formato legado restrito a inteiros exatos."
                                        + " POST /login/web e subrotas exigem HTTPS, Origin autorizada e X-ERP-Web: 1."
                                        + " Referência pública vinculada aos cookies HttpOnly __Host-erp-r- e __Host-erp-v-"
                                        + " com sufixo por sessão. Sem refresh no JSON web. SSO continua bloqueado."
                                        + " O canal legado não aceita sessões web.")
                                .version("2.0.0")
                                .contact(
                                        new Contact()
                                                .name("Time Backend")
                                )
                );
    }
}