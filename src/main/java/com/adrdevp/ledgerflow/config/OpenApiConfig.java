package com.adrdevp.ledgerflow.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition
public class OpenApiConfig {

    private static final String BEARER_SCHEME_NAME = "bearerAuth";
    private static final String PROBLEM_DETAIL_SCHEMA_NAME = "ProblemDetail";
    private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";

    private static final String ARCHITECTURAL_DESCRIPTION = """
            API backend 100 % Java 21 + Spring Boot 3.5 que implementa un **motor contable multi-moneda de partida doble** \
            con idempotencia estricta, concurrencia libre de *deadlocks*, tasas FX resilientes y webhooks firmados `HMAC-SHA256`.

            ### Guía Rápida para Evaluadores (4 pasos)
            1. **Registrar una cuenta `USER`:** ejecuta `POST /api/v1/auth/register` (cualquier campo `role` enviado es ignorado; siempre se asigna `USER`).
            2. **Obtener JWT:** ejecuta `POST /api/v1/auth/login` y copia el `accessToken`.
            3. **Autorizar Swagger UI:** pulsa el botón **Authorize** arriba a la derecha y pega el `accessToken` (sin el prefijo `Bearer `).
            4. **Probar el motor contable:** crea cuentas (`USD`, `EUR`, `DOP`), ejecuta depósitos y transferencias cross-currency `FX_TRANSFER` con la cabecera `Idempotency-Key`, reenvía la misma clave para comprobar el replay exacto (o cambia el monto para ver el `409 Conflict`) y explora `/api/v1/fx/**` y `/api/v1/webhooks/**`.

            ### Garantías de Arquitectura
            - **Partida doble inmutable (`append-only`):** cada movimiento inserta 2 filas (`DEBIT` y `CREDIT`) en `ledger_entries` usando `BigDecimal` (`HALF_EVEN`). En PostgreSQL, triggers bloquean `UPDATE` y `DELETE`; las reversiones generan asientos `REVERSAL`.
            - **Concurrencia segura:** `@Lock(LockModeType.PESSIMISTIC_WRITE)` ordenando siempre por `account.id` ascendente dentro de `@Transactional`.
            - **Idempotencia obligatoria:** `POST /api/v1/transactions/**` exige `Idempotency-Key` con hash SHA-256 del payload canónico.
            - **Resiliencia FX y Redis:** caché `fx:<BASE>:<QUOTE>` en Redis (Upstash TLS `rediss://`) → Resilience4j (`CircuitBreaker`, `Retry`, `TimeLimiter`) → fallback a PostgreSQL marcado `stale: true`.
            - **Errores estandarizados:** respuestas `400`, `401`, `403`, `404`, `409`, `422` y `429` en formato **RFC 7807 `ProblemDetail`** con `X-Correlation-Id` en cada petición.
            - **Acceso `AUDITOR` / `ADMIN`:** solicita credenciales de evaluación en `magabriel1604@gmail.com` o LinkedIn.
            """;

    @Bean
    public OpenAPI ledgerFlowOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("LedgerFlow API")
                        .version("1.0.0")
                        .description(ARCHITECTURAL_DESCRIPTION)
                        .contact(new Contact()
                                .name("Gabriel Mejía")
                                .email("magabriel1604@gmail.com"))
                        .license(new License()
                                .name("MIT License")
                                .url("https://opensource.org/licenses/MIT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME_NAME))
                .components(new Components()
                        .addSecuritySchemes(BEARER_SCHEME_NAME, new SecurityScheme()
                                .name(BEARER_SCHEME_NAME)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Provide a valid HS256 JWT access token obtained from POST /api/v1/auth/login")));
    }

    @Bean
    public OpenApiCustomizer problemDetailResponsesCustomizer() {
        Map<String, String> standardResponses = new LinkedHashMap<>();
        standardResponses.put("400", "Bad Request — Validation failure, missing Idempotency-Key, or malformed payload");
        standardResponses.put("401", "Unauthorized — Missing, invalid, or expired JWT access token");
        standardResponses.put("403", "Forbidden — Insufficient role permissions or resource ownership");
        standardResponses.put("404", "Not Found — Requested account, transaction, webhook, or FX pair not found");
        standardResponses.put("409", "Conflict — Duplicate resource, optimistic lock conflict, or Idempotency-Key payload mismatch");
        standardResponses.put("422", "Unprocessable Entity — Insufficient funds, frozen/closed account, or invalid transaction state");
        standardResponses.put("429", "Too Many Requests — Rate limit exceeded (see Retry-After header)");

        return openApi -> {
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            openApi.getComponents().addSchemas(PROBLEM_DETAIL_SCHEMA_NAME, buildProblemDetailSchema());
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().forEach((path, pathItem) -> {
                if (!path.startsWith("/api/v1/")) {
                    return;
                }
                pathItem.readOperationsMap().forEach((method, operation) -> {
                    if (operation.getResponses() == null) {
                        return;
                    }
                    standardResponses.forEach((code, description) -> {
                        if (!operation.getResponses().containsKey(code)) {
                            ApiResponse apiResponse = new ApiResponse()
                                    .description(description)
                                    .content(new Content().addMediaType(
                                            PROBLEM_JSON_MEDIA_TYPE,
                                            new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM_DETAIL_SCHEMA_NAME))
                                    ));
                            operation.getResponses().addApiResponse(code, apiResponse);
                        }
                    });

                    if (path.startsWith("/api/v1/transactions/") && "POST".equalsIgnoreCase(method.name())
                            && operation.getParameters() != null) {
                        operation.getParameters().stream()
                                .filter(p -> "Idempotency-Key".equalsIgnoreCase(p.getName()))
                                .forEach(p -> {
                                    p.setRequired(true);
                                    p.setDescription("Unique client-generated key (max 128 chars) preventing duplicate monetary mutations. "
                                            + "Same key + same payload replays the original response; same key + different payload returns 409 Conflict.");
                                    p.setExample("550e8400-e29b-41d4-a716-446655440000");
                                });
                    }
                });
            });
        };
    }

    private Schema<?> buildProblemDetailSchema() {
        ObjectSchema schema = new ObjectSchema();
        schema.setDescription("RFC 7807 ProblemDetail error response");
        schema.addProperty("type", new StringSchema().example("urn:ledgerflow:error:insufficient-funds"));
        schema.addProperty("title", new StringSchema().example("Insufficient Funds"));
        schema.addProperty("status", new IntegerSchema().example(422));
        schema.addProperty("detail", new StringSchema().example("Insufficient funds in account LF-USD-123456789012"));
        schema.addProperty("instance", new StringSchema().example("/api/v1/transactions/transfers"));
        schema.addProperty("code", new StringSchema().example("INSUFFICIENT_FUNDS"));
        schema.addProperty("timestamp", new StringSchema().example("2026-12-28T15:30:00Z"));
        schema.addProperty("errors", new ArraySchema().items(
                new ObjectSchema()
                        .addProperty("field", new StringSchema().example("amount"))
                        .addProperty("message", new StringSchema().example("Amount must be at least 0.01"))
        ));
        return schema;
    }
}
