package com.syntaxguard.review.dto;

import com.syntaxguard.review.domain.RepositoryConnection;

import java.time.Instant;
import java.util.UUID;

public record RepositoryResponse(
        UUID id,
        Long githubRepoId,
        String owner,
        String name,
        String fullName,
        String htmlUrl,
        String description,
        String defaultBranch,
        boolean webhookEnabled,
        boolean active,
        Instant connectedAt
) {
    public static RepositoryResponse from(RepositoryConnection connection) {
        return new RepositoryResponse(
                connection.getId(),
                connection.getGithubRepoId(),
                connection.getOwner(),
                connection.getName(),
                connection.getFullName(),
                connection.getHtmlUrl(),
                connection.getDescription(),
                connection.getDefaultBranch(),
                connection.isWebhookEnabled(),
                connection.isActive(),
                connection.getConnectedAt());
    }
}
