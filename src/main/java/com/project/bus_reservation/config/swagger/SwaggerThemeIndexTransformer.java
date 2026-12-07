package com.project.bus_reservation.config.swagger;

import jakarta.servlet.http.HttpServletRequest;
import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springdoc.core.properties.SwaggerUiOAuthProperties;
import org.springdoc.core.providers.ObjectMapperProvider;
import org.springdoc.webmvc.ui.SwaggerIndexPageTransformer;
import org.springdoc.webmvc.ui.SwaggerWelcomeCommon;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StreamUtils;
import org.springframework.web.servlet.resource.ResourceTransformerChain;
import org.springframework.web.servlet.resource.TransformedResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Swagger UI index transformer that keeps springdoc's normal behaviour (it rewrites
 * swagger-initializer.js with our config) and additionally inlines the custom theme into
 * {@code index.html}: styles in the head, a tiny boot script that applies the saved theme before
 * first paint, and the main enhancement script at the end of the body.
 *
 * <p>Assets live in {@code src/main/resources/swagger-theme/}. They are inlined so no extra public
 * routes or SecurityConfig rules are needed.
 */
class SwaggerThemeIndexTransformer extends SwaggerIndexPageTransformer {

    private static final String INDEX_PATTERN = "**/swagger-ui/**/index.html";

    private final AntPathMatcher matcher = new AntPathMatcher();
    private final String headInjection;
    private final String bodyInjection;

    SwaggerThemeIndexTransformer(SwaggerUiConfigProperties swaggerUiConfig,
                                 SwaggerUiOAuthProperties swaggerUiOAuthProperties,
                                 SwaggerWelcomeCommon swaggerWelcomeCommon,
                                 ObjectMapperProvider objectMapperProvider) {
        super(swaggerUiConfig, swaggerUiOAuthProperties, swaggerWelcomeCommon, objectMapperProvider);
        this.headInjection = """
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="color-scheme" content="light dark">
                <link rel="icon" type="image/svg+xml" href="%s">
                <link rel="icon" type="image/png" sizes="32x32" href="%s">
                <script>%s</script>
                <style id="fx-theme">%s</style>
                """.formatted(
                svgDataUri("swagger-theme/favicon.svg"),
                pngDataUri("swagger-theme/favicon-32.png"),
                read("swagger-theme/theme-boot.js"),
                read("swagger-theme/theme.css"));
        this.bodyInjection = "<script>" + read("swagger-theme/theme.js") + "</script>\n";
    }

    @Override
    public Resource transform(HttpServletRequest request, Resource resource,
                              ResourceTransformerChain transformerChain) throws IOException {
        Resource transformed = super.transform(request, resource, transformerChain);
        if (!matcher.match(INDEX_PATTERN, resource.getURL().toString())) {
            return transformed;
        }
        String html;
        try (InputStream in = transformed.getInputStream()) {
            html = StreamUtils.copyToString(in, StandardCharsets.UTF_8);
        }
        html = html.replaceAll("<link rel=\"icon\"[^>]*>\\s*", "") // Swagger's own favicons; ours are injected below
                .replace("</head>", headInjection + "</head>")
                .replace("</body>", bodyInjection + "</body>");
        return new TransformedResource(resource, html.getBytes(StandardCharsets.UTF_8));
    }

    private static String svgDataUri(String path) {
        String svg = read(path).replaceAll("\\s*\n\\s*", " ").trim();
        return "data:image/svg+xml," + URLEncoder.encode(svg, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String pngDataUri(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException("Missing Swagger theme asset: " + path, e);
        }
    }

    private static String read(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            // Guard against a stray closing tag ending the inline <script>/<style> early.
            return StreamUtils.copyToString(in, StandardCharsets.UTF_8)
                    .replace("</script", "<\\/script")
                    .replace("</style", "<\\/style");
        } catch (IOException e) {
            throw new UncheckedIOException("Missing Swagger theme asset: " + path, e);
        }
    }
}
