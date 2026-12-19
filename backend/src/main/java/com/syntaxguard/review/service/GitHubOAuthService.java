package com.syntaxguard.review.service;

import com.syntaxguard.review.config.AppProperties;
import com.syntaxguard.review.domain.AppUser;
import com.syntaxguard.review.domain.Role;
import com.syntaxguard.review.dto.UserResponse;
import com.syntaxguard.review.exception.NotFoundException;
import com.syntaxguard.review.exception.ServiceUnavailableException;
import com.syntaxguard.review.github.GitHubApiClient;
import com.syntaxguard.review.github.GitHubTokenResponse;
import com.syntaxguard.review.github.GitHubUser;
import com.syntaxguard.review.repository.UserRepository;
import com.syntaxguard.review.security.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Service
public class GitHubOAuthService {

    private static final Logger log = LoggerFactory.getLogger(GitHubOAuthService.class);
    private static final String AUTHORIZE_URL = "https://github.com/login/oauth/authorize";
    private static final String OAUTH_SCOPE = "read:user user:email repo";

    private final AppProperties properties;
    private final GitHubApiClient gitHubApiClient;
    private final UserRepository userRepository;
    private final JwtService jwtService;

    public GitHubOAuthService(AppProperties properties,
                              GitHubApiClient gitHubApiClient,
                              UserRepository userRepository,
                              JwtService jwtService) {
        this.properties = properties;
        this.gitHubApiClient = gitHubApiClient;
        this.userRepository = userRepository;
        this.jwtService = jwtService;
    }

    public String buildAuthorizeUrl() {
        AppProperties.Github github = requireGithubConfig();
        String state = jwtService.generateStateToken();
        return UriComponentsBuilder.fromUriString(AUTHORIZE_URL)
                .queryParam("client_id", github.clientId())
                .queryParam("redirect_uri", github.redirectUri())
                .queryParam("scope", OAUTH_SCOPE)
                .queryParam("state", state)
                .build()
                .encode()
                .toUriString();
    }

    /**
     * Exchanges the GitHub authorization code for an access token, upserts the
     * user and returns the frontend redirect URL carrying a SyntaxGuard JWT.
     */
    public String handleCallback(String code, String state) {
        String frontendUrl = frontendBaseUrl();
        if (!jwtService.isValidStateToken(state)) {
            return frontendUrl + "/login?error=invalid_state";
        }
        try {
            AppProperties.Github github = requireGithubConfig();
            GitHubTokenResponse tokenResponse = gitHubApiClient.exchangeCodeForToken(
                    github.clientId(), github.clientSecret(), code, github.redirectUri());
            if (tokenResponse == null || !StringUtils.hasText(tokenResponse.accessToken())) {
                log.warn("GitHub token exchange failed: {}",
                        tokenResponse != null && tokenResponse.error() != null ? tokenResponse.error() : "empty response");
                return frontendUrl + "/login?error=oauth_failed";
            }

            GitHubUser ghUser = gitHubApiClient.fetchUser(tokenResponse.accessToken());
            if (ghUser == null || ghUser.id() == null) {
                return frontendUrl + "/login?error=oauth_failed";
            }

            AppUser user = userRepository.findByGithubId(ghUser.id()).orElseGet(AppUser::new);
            user.setGithubId(ghUser.id());
            user.setLogin(ghUser.login());
            user.setName(StringUtils.hasText(ghUser.name()) ? ghUser.name() : ghUser.login());
            user.setEmail(ghUser.email());
            user.setAvatarUrl(ghUser.avatarUrl());
            user.setGithubAccessToken(tokenResponse.accessToken());
            if (user.getRole() == null) {
                user.setRole(Role.USER);
            }
            AppUser saved = userRepository.save(user);

            String token = jwtService.generateToken(saved);
            return frontendUrl + "/auth/callback?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            log.warn("GitHub OAuth callback failed: {}", ex.getMessage());
            return frontendUrl + "/login?error=oauth_failed";
        }
    }

    public String buildErrorRedirect(String error) {
        String safe = error == null ? "oauth_failed" : error.replaceAll("[^A-Za-z0-9_]", "");
        return frontendBaseUrl() + "/login?error=" + (safe.isBlank() ? "oauth_failed" : safe);
    }

    @Transactional(readOnly = true)
    public UserResponse currentUser(UUID userId) {
        return userRepository.findById(userId)
                .map(UserResponse::from)
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    private AppProperties.Github requireGithubConfig() {
        AppProperties.Github github = properties.github();
        if (github == null
                || !StringUtils.hasText(github.clientId())
                || !StringUtils.hasText(github.clientSecret())
                || !StringUtils.hasText(github.redirectUri())) {
            throw new ServiceUnavailableException(
                    "GitHub OAuth is not configured. Set GITHUB_CLIENT_ID, GITHUB_CLIENT_SECRET and GITHUB_OAUTH_REDIRECT_URI.");
        }
        return github;
    }

    private String frontendBaseUrl() {
        String url = properties.frontend() != null ? properties.frontend().url() : null;
        String base = StringUtils.hasText(url) ? url : "http://localhost:5173";
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }
}
