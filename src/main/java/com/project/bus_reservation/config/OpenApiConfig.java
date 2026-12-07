package com.project.bus_reservation.config;

import com.project.bus_reservation.config.security.PublicEndpoints;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.AntPathMatcher;

import java.util.Arrays;
import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Bus Reservation System API")
                        .version("1.0.0")
                        .description("REST API documentation for the Bus Reservation System application.")
                        .contact(new Contact()
                                .name("Bus Reservation Support")
                                .email("support@busreservation.com"))
                        .license(new License()
                                .name("Apache 2.0")
                                .url("https://springdoc.org")))
                .servers(List.of(
                        new Server().url("http://localhost:8080").description("Local Development Server")
                ))
                .components(new Components()
                        .addSecuritySchemes("Bearer Token", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Paste the Firebase ID Token here (without 'Bearer ' prefix)")))
                .addSecurityItem(new SecurityRequirement().addList("Bearer Token"));
    }

    /**
     * Marks the endpoints in {@link PublicEndpoints} as needing no token, so Swagger UI shows them
     * without a lock and the docs match SecurityConfig.
     */
    @Bean
    public OpenApiCustomizer publicEndpointsCustomizer() {
        AntPathMatcher matcher = new AntPathMatcher();
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().forEach((path, item) -> {
                markPublic(item.getGet(), path, PublicEndpoints.GET, matcher);
                markPublic(item.getPost(), path, PublicEndpoints.POST, matcher);
            });
        };
    }

    private static void markPublic(Operation operation, String path, String[] patterns, AntPathMatcher matcher) {
        // Path templates like /api/v1/buses/{busId}/seats match Ant patterns like /api/v1/buses/*/seats.
        if (operation != null && Arrays.stream(patterns).anyMatch(p -> matcher.match(p, path))) {
            operation.setSecurity(List.of());
        }
    }
}
