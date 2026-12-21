package com.tomato.live.common;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI document shown at /docs, with a "Authorize" button for Bearer JWTs. */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI tomatoOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Tomato Live API")
                        .version("1.0")
                        .description("""
                                Order dispatch and live tracking backend.
                                All JSON uses snake_case. Every error has the shape
                                {"error": {"code", "message", "details", "request_id"}}.
                                Live tracking: GET /api/orders/{id}/track (Server-Sent Events).
                                Browsers cannot set headers on EventSource, so the token may also be passed as ?access_token=."""))
                .components(new Components().addSecuritySchemes("bearer",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }
}
