package com.syntaxguard.review.dto;

import com.syntaxguard.review.domain.FindingSeverity;
import com.syntaxguard.review.domain.PullRequestReview;
import com.syntaxguard.review.domain.ReviewStatus;

import java.time.Instant;
import java.util.UUID;

public record ReviewSummaryResponse(
        UUID id,
        UUID repositoryId,
        String repositoryFullName,
        int prNumber,
        String prTitle,
        String prAuthor,
        String headSha,
        ReviewStatus status,
        Integer score,
        String summary,
        int filesChanged,
        String triggerSource,
        Instant createdAt,
        int findingCount,
        int criticalCount,
        int highCount
) {
    public static ReviewSummaryResponse from(PullRequestReview review) {
        int findingCount = review.getFindings().size();
        int critical = (int) review.getFindings().stream()
                .filter(finding -> finding.getSeverity() == FindingSeverity.CRITICAL).count();
        int high = (int) review.getFindings().stream()
                .filter(finding -> finding.getSeverity() == FindingSeverity.HIGH).count();
        return new ReviewSummaryResponse(
                review.getId(),
                review.getRepository().getId(),
                review.getRepository().getFullName(),
                review.getPrNumber(),
                review.getPrTitle(),
                review.getPrAuthor(),
                review.getHeadSha(),
                review.getStatus(),
                review.getScore(),
                review.getSummary(),
                review.getFilesChanged(),
                review.getTriggerSource(),
                review.getCreatedAt(),
                findingCount,
                critical,
                high);
    }
}
