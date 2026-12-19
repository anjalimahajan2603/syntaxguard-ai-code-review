package com.syntaxguard.review.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Github github,
        Ai ai,
        Jwt jwt,
        Cors cors,
        Frontend frontend,
        Review review
) {
    public record Github(
            String clientId,
            String clientSecret,
            String redirectUri,
            String apiBaseUrl,
            String webhookUrl,
            String webhookSecret
    ) {
    }

    public record Ai(
            boolean enabled,
            String apiUrl,
            String apiKey,
            String model,
            int timeoutSeconds
    ) {
    }

    public record Jwt(
            String secret,
            long expirationMs
    ) {
    }

    public record Cors(
            List<String> allowedOrigins
    ) {
    }

    public record Frontend(
            String url
    ) {
    }

    public record Review(
            int asyncCorePoolSize,
            int asyncMaxPoolSize,
            int asyncQueueCapacity
    ) {
    }
}
