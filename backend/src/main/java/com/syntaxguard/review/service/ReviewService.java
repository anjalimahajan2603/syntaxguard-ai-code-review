package com.syntaxguard.review.service;

import com.syntaxguard.review.domain.AppUser;
import com.syntaxguard.review.domain.FindingSeverity;
import com.syntaxguard.review.domain.FindingSource;
import com.syntaxguard.review.domain.PullRequestReview;
import com.syntaxguard.review.domain.RepositoryConnection;
import com.syntaxguard.review.domain.ReviewFinding;
import com.syntaxguard.review.domain.ReviewStatus;
import com.syntaxguard.review.dto.DashboardResponse;
import com.syntaxguard.review.dto.ReviewDetailResponse;
import com.syntaxguard.review.dto.ReviewSummaryResponse;
import com.syntaxguard.review.exception.NotFoundException;
import com.syntaxguard.review.github.GitHubPullRequest;
import com.syntaxguard.review.repository.PullRequestReviewRepository;
import com.syntaxguard.review.repository.RepositoryConnectionRepository;
import com.syntaxguard.review.repository.UserRepository;
import com.syntaxguard.review.security.AuthUser;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class ReviewService {

    private final PullRequestReviewRepository reviewRepository;
    private final RepositoryConnectionRepository connectionRepository;
    private final UserRepository userRepository;

    public ReviewService(PullRequestReviewRepository reviewRepository,
                         RepositoryConnectionRepository connectionRepository,
                         UserRepository userRepository) {
        this.reviewRepository = reviewRepository;
        this.connectionRepository = connectionRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public PullRequestReview createPending(RepositoryConnection connection, GitHubPullRequest pullRequest,
                                           String triggerSource, AppUser triggeredBy) {
        PullRequestReview review = new PullRequestReview();
        review.setRepository(connectionRepository.getReferenceById(connection.getId()));
        review.setPrNumber(pullRequest.number());
        review.setPrTitle(truncate(pullRequest.title(), 500));
        review.setPrAuthor(pullRequest.user() != null ? truncate(pullRequest.user().login(), 100) : null);
        review.setHeadSha(pullRequest.head() != null ? pullRequest.head().sha() : null);
        review.setBaseBranch(pullRequest.base() != null ? truncate(pullRequest.base().ref(), 150) : null);
        review.setHeadBranch(pullRequest.head() != null ? truncate(pullRequest.head().ref(), 150) : null);
        review.setHtmlUrl(truncate(pullRequest.htmlUrl(), 500));
        review.setStatus(ReviewStatus.PENDING);
        review.setFilesChanged(0);
        review.setTriggerSource(triggerSource);
        if (triggeredBy != null) {
            review.setTriggeredBy(userRepository.getReferenceById(triggeredBy.getId()));
        }
        return reviewRepository.save(review);
    }

    /**
     * Returns an existing PENDING/COMPLETED review for the same head commit so
     * repeated webhook deliveries do not create duplicate reviews.
     */
    @Transactional(readOnly = true)
    public Optional<PullRequestReview> findReusable(UUID repositoryId, int prNumber, String headSha) {
        if (headSha == null) {
            return Optional.empty();
        }
        return reviewRepository.findFirstByRepositoryIdAndPrNumberAndHeadShaOrderByCreatedAtDesc(repositoryId, prNumber, headSha)
                .filter(review -> review.getStatus() != ReviewStatus.FAILED);
    }

    @Transactional(readOnly = true)
    public ReviewSummaryResponse summary(UUID reviewId) {
        PullRequestReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new NotFoundException("Review not found"));
        return ReviewSummaryResponse.from(review);
    }

    @Transactional(readOnly = true)
    public ReviewContext loadContext(UUID reviewId) {
        PullRequestReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new NotFoundException("Review not found"));
        RepositoryConnection repository = review.getRepository();
        return new ReviewContext(repository.getOwner(), repository.getName(), review.getPrNumber(), review.getPrTitle());
    }

    @Transactional
    public void complete(UUID reviewId, int score, String summary, List<ReviewFinding> findings, int filesChanged) {
        PullRequestReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new NotFoundException("Review not found"));
        review.setStatus(ReviewStatus.COMPLETED);
        review.setScore(score);
        review.setSummary(truncate(summary, 4000));
        review.setFilesChanged(filesChanged);
        review.getFindings().clear();
        for (ReviewFinding finding : findings) {
            review.addFinding(finding);
        }
        reviewRepository.save(review);
    }

    @Transactional
    public void fail(UUID reviewId, String reason) {
        reviewRepository.findById(reviewId).ifPresent(review -> {
            review.setStatus(ReviewStatus.FAILED);
            review.setSummary(truncate("Review failed: " + (reason == null ? "unknown error" : reason), 4000));
            reviewRepository.save(review);
        });
    }

    @Transactional(readOnly = true)
    public List<ReviewSummaryResponse> listReviews(AuthUser principal, UUID repositoryId, int limit) {
        int size = Math.min(Math.max(limit, 1), 100);
        PageRequest page = PageRequest.of(0, size);
        List<PullRequestReview> reviews = repositoryId == null
                ? reviewRepository.findByRepositoryUserIdOrderByCreatedAtDesc(principal.id(), page)
                : reviewRepository.findByRepositoryUserIdAndRepositoryIdOrderByCreatedAtDesc(principal.id(), repositoryId, page);
        return reviews.stream().map(ReviewSummaryResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public ReviewDetailResponse getReview(UUID reviewId, AuthUser principal) {
        PullRequestReview review = reviewRepository.findByIdAndRepositoryUserId(reviewId, principal.id())
                .orElseThrow(() -> new NotFoundException("Review not found"));
        return ReviewDetailResponse.from(review);
    }

    @Transactional(readOnly = true)
    public DashboardResponse dashboard(AuthUser principal) {
        List<PullRequestReview> reviews = reviewRepository.findByRepositoryUserIdOrderByCreatedAtDesc(principal.id());

        long completed = reviews.stream().filter(r -> r.getStatus() == ReviewStatus.COMPLETED).count();
        long pending = reviews.stream().filter(r -> r.getStatus() == ReviewStatus.PENDING).count();
        long failed = reviews.stream().filter(r -> r.getStatus() == ReviewStatus.FAILED).count();

        double averageScore = reviews.stream()
                .filter(r -> r.getStatus() == ReviewStatus.COMPLETED && r.getScore() != null)
                .mapToInt(PullRequestReview::getScore)
                .average()
                .orElse(0.0);
        averageScore = Math.round(averageScore * 10.0) / 10.0;

        List<ReviewFinding> allFindings = reviews.stream()
                .flatMap(review -> review.getFindings().stream())
                .toList();

        Map<String, Long> bySeverity = new LinkedHashMap<>();
        for (FindingSeverity severity : FindingSeverity.values()) {
            bySeverity.put(severity.name(), allFindings.stream().filter(f -> f.getSeverity() == severity).count());
        }
        Map<String, Long> bySource = new LinkedHashMap<>();
        for (FindingSource source : FindingSource.values()) {
            bySource.put(source.name(), allFindings.stream().filter(f -> f.getSource() == source).count());
        }

        long connectedRepositories = connectionRepository.countByUserIdAndActiveTrue(principal.id());
        List<ReviewSummaryResponse> recent = reviews.stream().limit(5).map(ReviewSummaryResponse::from).toList();

        return new DashboardResponse(
                reviews.size(),
                completed,
                pending,
                failed,
                averageScore,
                allFindings.size(),
                bySeverity,
                bySource,
                connectedRepositories,
                recent);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
