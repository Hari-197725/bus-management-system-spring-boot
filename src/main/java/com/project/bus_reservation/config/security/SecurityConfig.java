package com.project.bus_reservation.config.security;

import com.project.bus_reservation.exception.enums.ErrorCode;
import com.project.bus_reservation.exception.response.ErrorResponse;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final FirebaseAuthFilter firebaseAuthFilter;
    private final ObjectMapper objectMapper;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            String authError = (String) request.getAttribute(FirebaseAuthFilter.AUTH_ERROR_ATTRIBUTE);
                            String message = authError != null
                                    ? "Invalid or expired Firebase token"
                                    : "Unauthorized: No valid Firebase token provided";
                            writeErrorResponse(response, HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.UNAUTHORIZED, message);
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                writeErrorResponse(response, HttpServletResponse.SC_FORBIDDEN, ErrorCode.ACCESS_DENIED,
                                        "Only admin can perform this action"))
                )
                .authorizeHttpRequests(auth -> auth
                        // Swagger UI, OpenAPI docs, and Spring Boot error endpoint
                        .requestMatchers(
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/v3/api-docs/**",
                                "/v3/api-docs.yaml",
                                "/error"
                        ).permitAll()

                        // Public GET endpoints
                        .requestMatchers(HttpMethod.GET,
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
                                "/api/v1/operator/*/route/*"
                        ).permitAll()

                        // Public auth endpoints (sign-up, sign-in, token refresh, login status)
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/auth/signup",
                                "/api/v1/auth/login",
                                "/api/v1/auth/login/custom-token",
                                "/api/v1/auth/refresh"
                        ).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/status").permitAll()

                        // Admin-only endpoints
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/users/*/revoke").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/operator",
                                "/api/v1/operator/*/bus",
                                "/api/v1/operator/*/route"
                        ).hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/user").hasRole("ADMIN")

                        // Authenticated user endpoints
                        .requestMatchers("/api/v1/user/**").authenticated()

                        // Require authentication for any other endpoint
                        .anyRequest().authenticated()
                )
                .addFilterBefore(firebaseAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    public UserDetailsService userDetailsService() {
        return username -> {
            throw new UsernameNotFoundException("Use Firebase ID tokens for authentication");
        };
    }

    /**
     * Prevents Spring Boot from registering FirebaseAuthFilter twice (once as a standalone servlet filter
     * and once inside Spring Security's SecurityFilterChain).
     */
    @Bean
    public FilterRegistrationBean<FirebaseAuthFilter> firebaseAuthFilterRegistration(FirebaseAuthFilter filter) {
        FilterRegistrationBean<FirebaseAuthFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    private void writeErrorResponse(HttpServletResponse response,
                                    int status,
                                    ErrorCode errorCode,
                                    String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ErrorResponse errorResponse = new ErrorResponse(errorCode.name(), message);
        response.getWriter().write(objectMapper.writeValueAsString(errorResponse));
    }
}
