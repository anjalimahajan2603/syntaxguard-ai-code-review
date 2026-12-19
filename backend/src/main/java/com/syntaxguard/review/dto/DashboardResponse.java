package com.syntaxguard.review.dto;

import java.util.List;
import java.util.Map;

public record DashboardResponse(
        long totalReviews,
        long completedReviews,
        long pendingReviews,
        long failedReviews,
        double averageScore,
        long totalFindings,
        Map<String, Long> findingsBySeverity,
        Map<String, Long> findingsBySource,
        long connectedRepositories,
        List<ReviewSummaryResponse> recentReviews
) {
}
