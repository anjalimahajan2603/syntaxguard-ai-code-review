package com.syntaxguard.review.dto;

import com.syntaxguard.review.github.GitHubPullRequest;

public record GitHubPullRequestResponse(
        int number,
        String title,
        String author,
        String authorAvatarUrl,
        String htmlUrl,
        String headSha,
        String headBranch,
        String baseBranch,
        String state,
        String createdAt,
        String updatedAt
) {
    public static GitHubPullRequestResponse from(GitHubPullRequest pullRequest) {
        return new GitHubPullRequestResponse(
                pullRequest.number(),
                pullRequest.title(),
                pullRequest.user() != null ? pullRequest.user().login() : null,
                pullRequest.user() != null ? pullRequest.user().avatarUrl() : null,
                pullRequest.htmlUrl(),
                pullRequest.head() != null ? pullRequest.head().sha() : null,
                pullRequest.head() != null ? pullRequest.head().ref() : null,
                pullRequest.base() != null ? pullRequest.base().ref() : null,
                pullRequest.state(),
                pullRequest.createdAt(),
                pullRequest.updatedAt());
    }
}
