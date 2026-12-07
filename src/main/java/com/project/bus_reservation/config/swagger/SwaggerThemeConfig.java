package com.project.bus_reservation.config.swagger;

import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springdoc.core.properties.SwaggerUiOAuthProperties;
import org.springdoc.core.providers.ObjectMapperProvider;
import org.springdoc.webmvc.ui.SwaggerIndexTransformer;
import org.springdoc.webmvc.ui.SwaggerWelcomeCommon;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;

/**
 * Registers the themed Swagger UI. springdoc only creates its default index transformer when no
 * {@link SwaggerIndexTransformer} bean exists, so this one replaces it.
 *
 * <p>{@code swagger-ui.properties} holds the Swagger UI defaults the theme relies on. Values in
 * application.properties override them.
 */
@Configuration
@PropertySource("classpath:swagger-ui.properties")
public class SwaggerThemeConfig {

    @Bean
    SwaggerIndexTransformer themedSwaggerIndexTransformer(SwaggerUiConfigProperties swaggerUiConfig,
                                                 SwaggerUiOAuthProperties swaggerUiOAuthProperties,
                                                 SwaggerWelcomeCommon swaggerWelcomeCommon,
                                                 ObjectMapperProvider objectMapperProvider) {
        return new SwaggerThemeIndexTransformer(swaggerUiConfig, swaggerUiOAuthProperties,
                swaggerWelcomeCommon, objectMapperProvider);
    }
}
