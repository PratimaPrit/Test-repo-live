package com.tomato.common;

import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.security.*;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.core.converter.ModelConverters;
import org.springdoc.core.customizers.OpenApiCustomizer;
import java.util.List;

@Configuration
public class WebConfiguration {
    @Bean SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.csrf(c->c.disable()).sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS)).authorizeHttpRequests(a->a.anyRequest().permitAll()).build();
    }
    @Bean PasswordEncoder passwords() { return PasswordEncoderFactories.createDelegatingPasswordEncoder(); }
    @Bean OpenAPI openapi() { return new OpenAPI().info(new Info().title("Tomato API").version("1.0.0")).components(new Components().addSecuritySchemes("bearer",new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"))).addSecurityItem(new SecurityRequirement().addList("bearer")); }
    /** Documents only the public API, and adds what no handler states: the shared error format, and which operations need no token. */
    @Bean OpenApiCustomizer publicApi() { return api->{
        api.getPaths().keySet().removeIf(path->path.startsWith("/internal/"));
        ModelConverters.getInstance(true).readAll(Docs.ErrorResponse.class).forEach(api::schema);
        var error=new ApiResponse().description("The request was refused").content(new Content().addMediaType("application/json",new MediaType().schema(new Schema<>().$ref("ErrorResponse"))));
        api.getPaths().forEach((path,item)->item.readOperations().forEach(operation->{
            operation.getResponses().addApiResponse("4XX",error);
            if(RequestFilter.isPublic(path))operation.setSecurity(List.of());
        }));
    }; }
}
