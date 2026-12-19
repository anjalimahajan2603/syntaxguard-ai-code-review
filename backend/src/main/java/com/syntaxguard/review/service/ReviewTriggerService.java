package com.syntaxguard.review.service;

import com.syntaxguard.review.domain.AppUser;
import com.syntaxguard.review.domain.PullRequestReview;
import com.syntaxguard.review.domain.RepositoryConnection;
import com.syntaxguard.review.dto.ReviewSummaryResponse;
import com.syntaxguard.review.exception.ApiException;
import com.syntaxguard.review.exception.BadRequestException;
import com.syntaxguard.review.exception.NotFoundException;
import com.syntaxguard.review.github.GitHubApiClient;
import com.syntaxguard.review.github.GitHubPullRequest;
import com.syntaxguard.review.repository.RepositoryConnectionRepository;
import com.syntaxguard.review.repository.UserRepository;
import com.syntaxguard.review.security.AuthUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientResponseException;

import java.util.Optional;
import java.util.UUID;

@Service
public class ReviewTriggerService {

    private final RepositoryConnectionRepository connectionRepository;
    private final UserRepository userRepository;
    private final GitHubApiClient gitHubApiClient;
    private final ReviewService reviewService;
    private final ReviewRunner reviewRunner;

    public ReviewTriggerService(RepositoryConnectionRepository connectionRepository,
                                UserRepository userRepository,
                                GitHubApiClient gitHubApiClient,
                                ReviewService reviewService,
                                ReviewRunner reviewRunner) {
        this.connectionRepository = connectionRepository;
        this.userRepository = userRepository;
        this.gitHubApiClient = gitHubApiClient;
        this.reviewService = reviewService;
        this.reviewRunner = reviewRunner;
    }

    public ReviewSummaryResponse triggerFromApi(AuthUser principal, UUID repositoryId, int prNumber) {
        RepositoryConnection connection = connectionRepository.findByIdAndUserId(repositoryId, principal.id())
                .filter(RepositoryConnection::isActive)
                .orElseThrow(() -> new NotFoundException("Repository connection not found"));
        AppUser user = userRepository.findById(principal.id())
                .orElseThrow(() -> new NotFoundException("User not found"));
        if (!StringUtils.hasText(user.getGithubAccessToken())) {
            throw new BadRequestException("GitHub account is not linked. Sign in with GitHub again.");
        }
        return trigger(connection, prNumber, "MANUAL", user, user.getGithubAccessToken());
    }

    public ReviewSummaryResponse triggerFromWebhook(RepositoryConnection connection, AppUser owner, int prNumber) {
        return trigger(connection, prNumber, "WEBHOOK", null, owner.getGithubAccessToken());
    }

    private ReviewSummaryResponse trigger(RepositoryConnection connection, int prNumber, String triggerSource,
                                          AppUser triggeredBy, String accessToken) {
        GitHubPullRequest pullRequest;
        try {
            pullRequest = gitHubApiClient.getPullRequest(accessToken, connection.getOwner(), connection.getName(), prNumber);
        } catch (RestClientResponseException ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY,
                    "GitHub API error while loading pull request #" + prNumber + " (HTTP " + ex.getStatusCode().value() + ")");
        }
        if (pullRequest == null) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "GitHub returned an empty response for pull request #" + prNumber);
        }

        String headSha = pullRequest.head() != null ? pullRequest.head().sha() : null;
        Optional<PullRequestReview> reusable = reviewService.findReusable(connection.getId(), prNumber, headSha);
        if (reusable.isPresent()) {
            return reviewService.summary(reusable.get().getId());
        }

        PullRequestReview review = reviewService.createPending(connection, pullRequest, triggerSource, triggeredBy);
        ReviewSummaryResponse response = reviewService.summary(review.getId());
        reviewRunner.runAsync(review.getId(), accessToken);
        return response;
    }
}
