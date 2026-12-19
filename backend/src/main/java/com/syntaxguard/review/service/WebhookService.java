package com.syntaxguard.review.service;

import com.syntaxguard.review.config.AppProperties;
import com.syntaxguard.review.domain.AppUser;
import com.syntaxguard.review.domain.RepositoryConnection;
import com.syntaxguard.review.dto.ReviewSummaryResponse;
import com.syntaxguard.review.exception.ApiException;
import com.syntaxguard.review.exception.BadRequestException;
import com.syntaxguard.review.exception.ServiceUnavailableException;
import com.syntaxguard.review.repository.RepositoryConnectionRepository;
import com.syntaxguard.review.repository.UserRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/**
 * Verifies GitHub webhook deliveries (HMAC-SHA256 over the raw body) and turns
 * pull_request events into queued reviews.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);
    private static final String SIGNATURE_PREFIX = "sha256=";
    private static final Set<String> TRIGGER_ACTIONS = Set.of("opened", "synchronize", "reopened");

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final RepositoryConnectionRepository connectionRepository;
    private final UserRepository userRepository;
    private final ReviewTriggerService reviewTriggerService;

    public WebhookService(AppProperties properties,
                          ObjectMapper objectMapper,
                          RepositoryConnectionRepository connectionRepository,
                          UserRepository userRepository,
                          ReviewTriggerService reviewTriggerService) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.connectionRepository = connectionRepository;
        this.userRepository = userRepository;
        this.reviewTriggerService = reviewTriggerService;
    }

    public WebhookResult handle(String payload, String signature, String event, String deliveryId) {
        String secret = properties.github() != null ? properties.github().webhookSecret() : null;
        if (!StringUtils.hasText(secret)) {
            throw new ServiceUnavailableException("Webhook secret is not configured. Set GITHUB_WEBHOOK_SECRET.");
        }
        if (!verifySignature(payload, signature, secret)) {
            log.warn("Rejected webhook delivery {} with an invalid signature", deliveryId);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature");
        }
        if (!StringUtils.hasText(event)) {
            throw new BadRequestException("Missing X-GitHub-Event header");
        }
        if ("ping".equals(event)) {
            return new WebhookResult("pong");
        }
        if (!"pull_request".equals(event)) {
            return new WebhookResult("Event '" + event + "' ignored");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(payload);
        } catch (JsonProcessingException ex) {
            throw new BadRequestException("Webhook payload is not valid JSON");
        }
        String action = root.path("action").asText("");
        if (!TRIGGER_ACTIONS.contains(action)) {
            return new WebhookResult("Action '" + action + "' does not trigger a review");
        }

        long repositoryId = root.path("repository").path("id").asLong(0);
        int prNumber = root.path("number").asInt(0);
        if (repositoryId <= 0 || prNumber <= 0) {
            throw new BadRequestException("Webhook payload is missing repository.id or number");
        }

        RepositoryConnection connection = connectionRepository.findByGithubRepoId(repositoryId)
                .filter(RepositoryConnection::isActive)
                .orElse(null);
        if (connection == null) {
            return new WebhookResult("Repository is not connected to SyntaxGuard; ignored");
        }
        AppUser owner = userRepository.findById(connection.getUser().getId()).orElse(null);
        if (owner == null || !StringUtils.hasText(owner.getGithubAccessToken())) {
            return new WebhookResult("Repository owner has no linked GitHub token; ignored");
        }

        ReviewSummaryResponse review = reviewTriggerService.triggerFromWebhook(connection, owner, prNumber);
        log.info("Webhook delivery {} ({} #{}) queued review {} for {}", deliveryId, action, prNumber, review.id(), connection.getFullName());
        return new WebhookResult("Review " + review.id() + " queued for " + connection.getFullName() + "#" + prNumber);
    }

    private boolean verifySignature(String payload, String signature, String secret) {
        if (payload == null || signature == null || !signature.startsWith(SIGNATURE_PREFIX)) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            byte[] provided = HexFormat.of().parseHex(signature.substring(SIGNATURE_PREFIX.length()).trim());
            return MessageDigest.isEqual(expected, provided);
        } catch (Exception ex) {
            return false;
        }
    }

    public record WebhookResult(String message) {
    }
}
