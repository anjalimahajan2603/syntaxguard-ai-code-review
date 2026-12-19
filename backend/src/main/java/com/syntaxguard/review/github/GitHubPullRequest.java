package com.syntaxguard.review.github;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record GitHubPullRequest(
        int number,
        String title,
        String state,
        @JsonProperty("html_url") String htmlUrl,
        @JsonProperty("created_at") String createdAt,
        @JsonProperty("updated_at") String updatedAt,
        User user,
        Head head,
        Base base
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record User(String login, @JsonProperty("avatar_url") String avatarUrl) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Head(String sha, String ref) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Base(String ref) {
    }
}
