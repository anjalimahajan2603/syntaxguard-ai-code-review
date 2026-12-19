package com.syntaxguard.review.service;

import com.syntaxguard.review.config.AppProperties;
import com.syntaxguard.review.domain.AppUser;
import com.syntaxguard.review.domain.RepositoryConnection;
import com.syntaxguard.review.dto.ConnectRepositoryRequest;
import com.syntaxguard.review.dto.GitHubPullRequestResponse;
import com.syntaxguard.review.dto.GitHubRepoResponse;
import com.syntaxguard.review.dto.RepositoryResponse;
import com.syntaxguard.review.exception.ApiException;
import com.syntaxguard.review.exception.BadRequestException;
import com.syntaxguard.review.exception.ConflictException;
import com.syntaxguard.review.exception.NotFoundException;
import com.syntaxguard.review.github.GitHubApiClient;
import com.syntaxguard.review.github.GitHubPullRequest;
import com.syntaxguard.review.github.GitHubRepo;
import com.syntaxguard.review.repository.RepositoryConnectionRepository;
import com.syntaxguard.review.repository.UserRepository;
import com.syntaxguard.review.security.AuthUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class RepositoryService {

    private static final Logger log = LoggerFactory.getLogger(RepositoryService.class);

    private final RepositoryConnectionRepository connectionRepository;
    private final UserRepository userRepository;
    private final GitHubApiClient gitHubApiClient;
    private final AppProperties properties;

    public RepositoryService(RepositoryConnectionRepository connectionRepository,
                             UserRepository userRepository,
                             GitHubApiClient gitHubApiClient,
                             AppProperties properties) {
        this.connectionRepository = connectionRepository;
        this.userRepository = userRepository;
        this.gitHubApiClient = gitHubApiClient;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public List<RepositoryResponse> listMine(AuthUser principal) {
        return connectionRepository.findByUserIdOrderByConnectedAtDesc(principal.id())
                .stream()
                .map(RepositoryResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<GitHubRepoResponse> availableRepositories(AuthUser principal) {
        AppUser user = requireUser(principal);
        String token = requireGithubToken(user);
        List<GitHubRepo> repos = fetch(() -> gitHubApiClient.listUserRepos(token), "list your GitHub repositories");
        return repos.stream()
                .map(repo -> GitHubRepoResponse.from(repo, connectionRepository.existsByGithubRepoId(repo.id())))
                .toList();
    }

    @Transactional
    public RepositoryResponse connect(AuthUser principal, ConnectRepositoryRequest request) {
        AppUser user = requireUser(principal);
        String token = requireGithubToken(user);
        String owner = request.owner().trim();
        String name = request.name().trim();

        GitHubRepo repo = fetch(() -> gitHubApiClient.getRepository(token, owner, name),
                "load repository " + owner + "/" + name);

        Optional<RepositoryConnection> existing = connectionRepository.findByGithubRepoId(repo.id());
        if (existing.isPresent()) {
            RepositoryConnection connection = existing.get();
            if (!connection.getUser().getId().equals(user.getId())) {
                throw new ConflictException("This repository is already connected by another SyntaxGuard user");
            }
            if (connection.isActive()) {
                throw new ConflictException("This repository is already connected");
            }
            connection.setActive(true);
            applyRepoMetadata(connection, repo);
            registerWebhookSafely(connection, token);
            return RepositoryResponse.from(connectionRepository.save(connection));
        }

        RepositoryConnection connection = new RepositoryConnection();
        connection.setUser(user);
        connection.setGithubRepoId(repo.id());
        connection.setActive(true);
        applyRepoMetadata(connection, repo);
        registerWebhookSafely(connection, token);
        return RepositoryResponse.from(connectionRepository.save(connection));
    }

    @Transactional
    public void disconnect(UUID connectionId, AuthUser principal) {
        RepositoryConnection connection = connectionRepository.findByIdAndUserId(connectionId, principal.id())
                .orElseThrow(() -> new NotFoundException("Repository connection not found"));
        if (!connection.isActive()) {
            return;
        }
        AppUser user = requireUser(principal);
        if (connection.getWebhookId() != null && StringUtils.hasText(user.getGithubAccessToken())) {
            Long hookId = connection.getWebhookId();
            try {
                gitHubApiClient.deleteWebhook(user.getGithubAccessToken(), connection.getOwner(), connection.getName(), hookId);
            } catch (Exception ex) {
                log.warn("Could not delete webhook {} for {}: {}", hookId, connection.getFullName(), ex.getMessage());
            }
        }
        connection.setActive(false);
        connection.setWebhookEnabled(false);
        connection.setWebhookId(null);
        connectionRepository.save(connection);
    }

    @Transactional(readOnly = true)
    public List<GitHubPullRequestResponse> listOpenPullRequests(AuthUser principal, UUID connectionId) {
        RepositoryConnection connection = requireActiveOwnedConnection(principal, connectionId);
        AppUser user = requireUser(principal);
        String token = requireGithubToken(user);
        List<GitHubPullRequest> pulls = fetch(
                () -> gitHubApiClient.listOpenPullRequests(token, connection.getOwner(), connection.getName()),
                "list pull requests for " + connection.getFullName());
        return pulls.stream().map(GitHubPullRequestResponse::from).toList();
    }

    private RepositoryConnection requireActiveOwnedConnection(AuthUser principal, UUID connectionId) {
        RepositoryConnection connection = connectionRepository.findByIdAndUserId(connectionId, principal.id())
                .orElseThrow(() -> new NotFoundException("Repository connection not found"));
        if (!connection.isActive()) {
            throw new BadRequestException("Repository connection is inactive. Reconnect it to continue.");
        }
        return connection;
    }

    private void applyRepoMetadata(RepositoryConnection connection, GitHubRepo repo) {
        connection.setOwner(repo.owner() != null ? repo.owner().login() : connection.getOwner());
        connection.setName(repo.name());
        connection.setFullName(repo.fullName());
        connection.setHtmlUrl(repo.htmlUrl());
        connection.setDescription(truncate(repo.description(), 1000));
        connection.setDefaultBranch(repo.defaultBranch());
    }

    private void registerWebhookSafely(RepositoryConnection connection, String token) {
        AppProperties.Github github = properties.github();
        if (github == null || !StringUtils.hasText(github.webhookUrl()) || !StringUtils.hasText(github.webhookSecret())) {
            connection.setWebhookEnabled(false);
            return;
        }
        try {
            Long hookId = gitHubApiClient.createPullRequestWebhook(token, connection.getOwner(), connection.getName(),
                    github.webhookUrl(), github.webhookSecret());
            if (hookId != null) {
                connection.setWebhookId(hookId);
                connection.setWebhookEnabled(true);
            }
        } catch (Exception ex) {
            log.warn("Could not register webhook for {}: {}", connection.getFullName(), ex.getMessage());
            connection.setWebhookEnabled(false);
        }
    }

    private AppUser requireUser(AuthUser principal) {
        return userRepository.findById(principal.id())
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    private String requireGithubToken(AppUser user) {
        if (!StringUtils.hasText(user.getGithubAccessToken())) {
            throw new BadRequestException("GitHub account is not linked. Sign in with GitHub again.");
        }
        return user.getGithubAccessToken();
    }

    private <T> T fetch(Supplier<T> call, String description) {
        try {
            T result = call.get();
            if (result == null) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "GitHub returned an empty response while trying to " + description);
            }
            return result;
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            String hint = switch (status) {
                case 401 -> "GitHub rejected the access token. Sign in with GitHub again.";
                case 403 -> "GitHub denied access or the rate limit was reached.";
                case 404 -> "Repository or pull request was not found on GitHub (or the token lacks access).";
                case 422 -> "GitHub rejected the request as unprocessable.";
                default -> "GitHub API error.";
            };
            throw new ApiException(HttpStatus.BAD_GATEWAY,
                    hint + " (HTTP " + status + " while trying to " + description + ")");
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
