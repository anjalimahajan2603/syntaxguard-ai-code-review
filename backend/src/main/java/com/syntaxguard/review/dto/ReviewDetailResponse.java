package com.syntaxguard.review.dto;

import com.syntaxguard.review.domain.FindingSeverity;
import com.syntaxguard.review.domain.PullRequestReview;
import com.syntaxguard.review.domain.ReviewFinding;
import com.syntaxguard.review.domain.ReviewStatus;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public record ReviewDetailResponse(
        UUID id,
        UUID repositoryId,
        String repositoryFullName,
        int prNumber,
        String prTitle,
        String prAuthor,
        String headSha,
        String baseBranch,
        String headBranch,
        String htmlUrl,
        ReviewStatus status,
        Integer score,
        String summary,
        int filesChanged,
        String triggerSource,
        String triggeredBy,
        Instant createdAt,
        List<FindingResponse> findings,
        int criticalCount,
        int highCount
) {
    public static ReviewDetailResponse from(PullRequestReview review) {
        List<ReviewFinding> ordered = review.getFindings().stream()
                .sorted(Comparator
                        .comparingInt((ReviewFinding finding) -> finding.getSeverity().ordinal())
                        .thenComparing(finding -> finding.getFilePath() == null ? "" : finding.getFilePath())
                        .thenComparing(finding -> finding.getLineNumber() == null ? 0 : finding.getLineNumber()))
                .toList();
        int critical = (int) ordered.stream().filter(f -> f.getSeverity() == FindingSeverity.CRITICAL).count();
        int high = (int) ordered.stream().filter(f -> f.getSeverity() == FindingSeverity.HIGH).count();
        return new ReviewDetailResponse(
                review.getId(),
                review.getRepository().getId(),
                review.getRepository().getFullName(),
                review.getPrNumber(),
                review.getPrTitle(),
                review.getPrAuthor(),
                review.getHeadSha(),
                review.getBaseBranch(),
                review.getHeadBranch(),
                review.getHtmlUrl(),
                review.getStatus(),
                review.getScore(),
                review.getSummary(),
                review.getFilesChanged(),
                review.getTriggerSource(),
                review.getTriggeredBy() != null ? review.getTriggeredBy().getLogin() : null,
                review.getCreatedAt(),
                ordered.stream().map(FindingResponse::from).toList(),
                critical,
                high);
    }
}
