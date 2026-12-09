package com.project.bus_reservation.config.security;

/**
 * Endpoints that do not require a Firebase ID token.
 *
 * <p>Single source of truth for {@link SecurityConfig} (which permits them) and the OpenAPI
 * customizer (which marks them as public so Swagger UI shows no lock and does not remind the
 * user to authorize). Patterns use Ant syntax; {@code *} matches one path segment.
 */
public final class PublicEndpoints {

    /** Swagger UI, OpenAPI docs and the error endpoint (any method). */
    public static final String[] DOCS = {
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/v3/api-docs.yaml",
            "/error"
    };

    public static final String[] GET = {
            "/api/v1/bus",
            "/api/v1/seat",
            "/api/v1/buses/*/seats",
            "/api/v1/buses/*/seats/*",
            "/api/v1/operator",
            "/api/v1/operator/*",
            "/api/v1/operator/*/bus",
            "/api/v1/operator/*/bus/*",
            "/api/v1/operator/*/bus/*/route",
            "/api/v1/operator/*/route",
            "/api/v1/operator/*/route/*",
            "/api/v1/auth/status"
    };

    public static final String[] POST = {
            "/api/v1/auth/signup",
            "/api/v1/auth/login",
            "/api/v1/auth/login/custom-token",
            "/api/v1/auth/refresh",
            "/api/v1/auth/forgot-password"
    };

    private PublicEndpoints() {
    }
}
