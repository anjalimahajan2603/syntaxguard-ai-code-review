package com.syntaxguard.review.github;

import com.syntaxguard.review.config.AppProperties;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Thin wrapper around the GitHub REST API (OAuth token exchange, repositories,
 * pull requests, PR diffs and repository webhooks). All calls use the signed-in
 * user's OAuth access token.
 */
@Component
public class GitHubApiClient {

    private static final String DIFF_MEDIA_TYPE = "application/vnd.github.v3.diff";

    private final RestClient apiClient;
    private final RestClient oauthClient;

    public GitHubApiClient(AppProperties properties) {
        String baseUrl = properties.github() != null && StringUtils.hasText(properties.github().apiBaseUrl())
                ? properties.github().apiBaseUrl()
                : "https://api.github.com";
        this.apiClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .build();
        this.oauthClient = RestClient.builder()
                .baseUrl("https://github.com")
                .build();
    }

    public GitHubTokenResponse exchangeCodeForToken(String clientId, String clientSecret, String code, String redirectUri) {
        String form = "client_id=" + encode(clientId)
                + "&client_secret=" + encode(clientSecret)
                + "&code=" + encode(code)
                + "&redirect_uri=" + encode(redirectUri);
        return oauthClient.post()
                .uri("/login/oauth/access_token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)
                .body(form)
                .retrieve()
                .body(GitHubTokenResponse.class);
    }

    public GitHubUser fetchUser(String accessToken) {
        return apiClient.get()
                .uri("/user")
                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                .retrieve()
                .body(GitHubUser.class);
    }

    public List<GitHubRepo> listUserRepos(String accessToken) {
        List<GitHubRepo> repos = apiClient.get()
                .uri("/user/repos?sort=updated&per_page=100&affiliation=owner,collaborator,organization_member")
                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                .retrieve()
                .body(new ParameterizedTypeReference<List<GitHubRepo>>() {
                });
        return repos == null ? List.of() : repos;
    }

    public GitHubRepo getRepository(String accessToken, String owner, String repo) {
        return apiClient.get()
                .uri("/repos/{owner}/{repo}", owner, repo)
                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                .retrieve()
                .body(GitHubRepo.class);
    }

    public List<GitHubPullRequest> listOpenPullRequests(String accessToken, String owner, String repo) {
        List<GitHubPullRequest> pulls = apiClient.get()
                .uri("/repos/{owner}/{repo}/pulls?state=open&per_page=50&sort=updated&direction=desc", owner, repo)
                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                .retrieve()
                .body(new ParameterizedTypeReference<List<GitHubPullRequest>>() {
                });
        return pulls == null ? List.of() : pulls;
    }

    public GitHubPullRequest getPullRequest(String accessToken, String owner, String repo, int number) {
        return apiClient.get()
                .uri("/repos/{owner}/{repo}/pulls/{number}", owner, repo, number)
                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                .retrieve()
                .body(GitHubPullRequest.class);
    }

    public String fetchPullRequestDiff(String accessToken, String owner, String repo, int number) {
        String diff = apiClient.get()
                .uri("/repos/{owner}/{repo}/pulls/{number}", owner, repo, number)
                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                .accept(MediaType.parseMediaType(DIFF_MEDIA_TYPE))
                .retrieve()
                .body(String.class);
        return diff == null ? "" : diff;
    }

    public Long createPullRequestWebhook(String accessToken, String owner, String repo, String callbackUrl, String secret) {
        Map<String, Object> body = Map.of(
                "name", "web",
                "active", true,
                "events", List.of("pull_request"),
                "config", Map.of(
                        "url", callbackUrl,
                        "content_type", "json",
                        "secret", secret));
        GitHubHook hook = apiClient.post()
                .uri("/repos/{owner}/{repo}/hooks", owner, repo)
                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                .body(body)
                .retrieve()
                .body(GitHubHook.class);
        return hook == null ? null : hook.id();
    }

    public void deleteWebhook(String accessToken, String owner, String repo, Long hookId) {
        apiClient.delete()
                .uri("/repos/{owner}/{repo}/hooks/{hookId}", owner, repo, hookId)
                .header(HttpHeaders.AUTHORIZATION, bearer(accessToken))
                .retrieve()
                .toBodilessEntity();
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
