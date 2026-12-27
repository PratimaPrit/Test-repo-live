package com.tomato.common.web;

import com.tomato.common.security.RequestFilter;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.*;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.*;

@Configuration
class OpenApiConfig {
    @Bean
    OpenAPI openApi() {
        var bearer = new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT");
        return new OpenAPI()
                .info(new Info().title("Tomato API").version("1.0.0"))
                .addServersItem(new Server().url("/"))
                .components(new Components().addSecuritySchemes("bearer", bearer))
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }

    /** Adds errors and sign-in to the API docs. */
    @Bean
    OpenApiCustomizer sharedDocs() {
        return api -> {
            ModelConverters.getInstance(true).readAll(Docs.ErrorResponse.class).forEach(api::schema);
            var json = new MediaType().schema(new Schema<>().$ref("ErrorResponse"));
            var error = new ApiResponse()
                    .description("The request was refused")
                    .content(new Content().addMediaType("application/json", json));
            api.getPaths()
                    .forEach((path, item) -> item.readOperations().forEach(operation -> {
                        operation.getResponses().addApiResponse("4XX", error);
                        if (RequestFilter.isPublic(path)) operation.setSecurity(List.of());
                    }));
        };
    }
}
