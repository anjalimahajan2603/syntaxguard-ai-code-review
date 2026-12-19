package com.syntaxguard.review.service;

import com.syntaxguard.review.config.AppProperties;
import com.syntaxguard.review.domain.FindingSeverity;
import com.syntaxguard.review.domain.FindingSource;
import com.syntaxguard.review.domain.ReviewFinding;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Optional AI review pass against any OpenAI-compatible chat-completions
 * endpoint. Disabled unless AI_REVIEW_ENABLED=true and AI_API_KEY is set.
 * Any failure degrades gracefully to rule-based findings only.
 */
@Service
public class AiReviewService {

    private static final Logger log = LoggerFactory.getLogger(AiReviewService.class);
    private static final int MAX_DIFF_CHARS = 12_000;
    private static final int MAX_FINDINGS = 20;

    private static final String SYSTEM_PROMPT = """
            You are SyntaxGuard, an automated pull request reviewer.
            Analyse ONLY the added lines in the unified diff and report concrete, high-signal issues
            (security vulnerabilities, correctness bugs, resource leaks, race conditions, missing tests).
            Respond with a single JSON object and nothing else, using this exact shape:
            {"findings":[{"ruleId":"SHORT_CODE","category":"SECURITY|BUG_RISK|MAINTAINABILITY|TESTING|PERFORMANCE","severity":"CRITICAL|HIGH|MEDIUM|LOW|INFO","filePath":"path/in/diff","lineNumber":42,"title":"short title","description":"why it is a problem","suggestion":"how to fix it"}]}
            Return {"findings":[]} when you find nothing worth reporting. Never invent files or line numbers.
            """;

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public AiReviewService(AppProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        int timeoutSeconds = properties.ai() != null ? Math.max(5, properties.ai().timeoutSeconds()) : 30;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public boolean isEnabled() {
        return properties.ai() != null
                && properties.ai().enabled()
                && StringUtils.hasText(properties.ai().apiKey())
                && StringUtils.hasText(properties.ai().apiUrl());
    }

    public List<ReviewFinding> review(String diff, String prTitle) {
        if (!isEnabled() || !StringUtils.hasText(diff)) {
            return List.of();
        }
        String truncatedDiff = diff.length() > MAX_DIFF_CHARS
                ? diff.substring(0, MAX_DIFF_CHARS) + "\n... [diff truncated]"
                : diff;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.ai().model());
        body.put("temperature", 0.1);
        body.put("messages", List.of(
                Map.of("role", "system", "content", SYSTEM_PROMPT),
                Map.of("role", "user", "content",
                        "Pull request title: " + (prTitle == null ? "(untitled)" : prTitle)
                                + "\n\nUnified diff:\n" + truncatedDiff)));

        try {
            JsonNode response = restClient.post()
                    .uri(properties.ai().apiUrl())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.ai().apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null) {
                return List.of();
            }
            String content = response.path("choices").path(0).path("message").path("content").asText("");
            return parseFindings(content);
        } catch (Exception ex) {
            log.warn("AI review call failed; continuing with rule-based findings only: {}", ex.getMessage());
            return List.of();
        }
    }

    private List<ReviewFinding> parseFindings(String content) {
        if (!StringUtils.hasText(content)) {
            return List.of();
        }
        String cleaned = content.trim();
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "");
        }
        try {
            JsonNode root = objectMapper.readTree(cleaned);
            JsonNode array = root.isArray() ? root : root.path("findings");
            if (!array.isArray()) {
                return List.of();
            }
            List<ReviewFinding> findings = new ArrayList<>();
            for (JsonNode node : array) {
                if (findings.size() >= MAX_FINDINGS) {
                    break;
                }
                if (!node.isObject()) {
                    continue;
                }
                String title = truncate(text(node, "title", "AI review finding"), 200);
                String description = truncate(text(node, "description", "The AI reviewer flagged this change."), 4000);
                String suggestion = truncate(nullableText(node, "suggestion"), 1000);
                String ruleId = normalizeRuleId(text(node, "ruleId", "AI_FINDING"));
                String category = normalizeCategory(text(node, "category", "MAINTAINABILITY"));
                FindingSeverity severity = parseSeverity(text(node, "severity", "MEDIUM"));
                String filePath = truncate(nullableText(node, "filePath"), 500);
                Integer lineNumber = node.hasNonNull("lineNumber") && node.get("lineNumber").canConvertToInt()
                        ? node.get("lineNumber").asInt() : null;
                findings.add(new ReviewFinding(ruleId, category, severity, FindingSource.AI,
                        filePath, lineNumber, title, description, suggestion));
            }
            return findings;
        } catch (Exception ex) {
            log.warn("Could not parse AI review response: {}", ex.getMessage());
            return List.of();
        }
    }

    private static String text(JsonNode node, String field, String fallback) {
        String value = nullableText(node, field);
        return StringUtils.hasText(value) ? value.trim() : fallback;
    }

    private static String nullableText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static String normalizeRuleId(String raw) {
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        if (normalized.isBlank()) {
            return "AI_FINDING";
        }
        return normalized.length() > 50 ? normalized.substring(0, 50) : normalized;
    }

    private static String normalizeCategory(String raw) {
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z_]", "_");
        List<String> allowed = List.of("SECURITY", "BUG_RISK", "MAINTAINABILITY", "TESTING", "PERFORMANCE");
        if (allowed.contains(normalized)) {
            return normalized;
        }
        if (normalized.contains("SECUR")) {
            return "SECURITY";
        }
        if (normalized.contains("TEST")) {
            return "TESTING";
        }
        if (normalized.contains("PERF")) {
            return "PERFORMANCE";
        }
        if (normalized.contains("BUG") || normalized.contains("CORRECT")) {
            return "BUG_RISK";
        }
        return "MAINTAINABILITY";
    }

    private static FindingSeverity parseSeverity(String raw) {
        try {
            return FindingSeverity.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return FindingSeverity.MEDIUM;
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
