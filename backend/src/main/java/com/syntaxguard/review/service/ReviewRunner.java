package com.syntaxguard.review.service;

import com.syntaxguard.review.domain.ReviewFinding;
import com.syntaxguard.review.github.GitHubApiClient;
import com.syntaxguard.review.service.ReviewRuleEngine.Analysis;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Runs a queued review asynchronously: fetch PR diff -> rule engine -> optional
 * AI review -> score -> persist. Failures are recorded on the review itself.
 */
@Component
public class ReviewRunner {

    private static final Logger log = LoggerFactory.getLogger(ReviewRunner.class);

    private final ReviewService reviewService;
    private final GitHubApiClient gitHubApiClient;
    private final ReviewRuleEngine reviewRuleEngine;
    private final AiReviewService aiReviewService;

    public ReviewRunner(ReviewService reviewService,
                        GitHubApiClient gitHubApiClient,
                        ReviewRuleEngine reviewRuleEngine,
                        AiReviewService aiReviewService) {
        this.reviewService = reviewService;
        this.gitHubApiClient = gitHubApiClient;
        this.reviewRuleEngine = reviewRuleEngine;
        this.aiReviewService = aiReviewService;
    }

    @Async("reviewExecutor")
    public void runAsync(UUID reviewId, String accessToken) {
        try {
            ReviewContext context = reviewService.loadContext(reviewId);
            String diff = gitHubApiClient.fetchPullRequestDiff(accessToken, context.owner(), context.repoName(), context.prNumber());

            Analysis analysis = reviewRuleEngine.analyze(diff);
            List<ReviewFinding> findings = new ArrayList<>(analysis.findings());
            findings.addAll(aiReviewService.review(diff, context.prTitle()));

            int score = ReviewScoring.score(findings);
            String summary = ReviewScoring.summarize(findings, analysis.filesChanged(), score);
            reviewService.complete(reviewId, score, summary, findings, analysis.filesChanged());
            log.info("Completed review {} for {}#{} — score {}/100, {} finding(s)",
                    reviewId, context.owner() + "/" + context.repoName(), context.prNumber(), score, findings.size());
        } catch (Exception ex) {
            log.error("Review {} failed", reviewId, ex);
            try {
                reviewService.fail(reviewId, ex.getMessage());
            } catch (Exception inner) {
                log.error("Could not mark review {} as FAILED", reviewId, inner);
            }
        }
    }
}
