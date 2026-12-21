package com.tomato.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI tomatoOpenAPI() {
        final String schemeName = "bearerAuth";
        return new OpenAPI()
                .info(new Info()
                        .title("Tomato — Food Delivery & Rider Dispatch API")
                        .version("1.0.0")
                        .description("""
                                Production-grade backend for real-time food delivery and concurrency-safe rider dispatch.
                                Features: JWT Auth (RBAC), Idempotent Orders, Strict State Machine, HMAC-SHA256 Payment Webhooks,
                                Redis GEO live locations, Transactional Outbox + RabbitMQ Async Dispatch, Deadlock-free Atomic Offer Acceptance,
                                SSE Real-Time Tracking with Redis Pub/Sub, Tool-Grounded AI Customer Support, and Evaluation Hooks.
                                """))
                .addSecurityItem(new SecurityRequirement().addList(schemeName))
                .components(new Components()
                        .addSecuritySchemes(schemeName, new SecurityScheme()
                                .name(schemeName)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }
}

