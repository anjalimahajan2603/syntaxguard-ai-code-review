package com.syntaxguard.review.service;

import com.syntaxguard.review.domain.FindingSeverity;
import com.syntaxguard.review.domain.FindingSource;
import com.syntaxguard.review.domain.ReviewFinding;

import java.util.List;

/**
 * Review scoring: start at 100 and subtract a fixed penalty per finding
 * severity. The result is clamped to [0, 100] (higher is healthier).
 */
public final class ReviewScoring {

    private ReviewScoring() {
    }

    public static int score(List<ReviewFinding> findings) {
        int penalty = 0;
        for (ReviewFinding finding : findings) {
            penalty += switch (finding.getSeverity()) {
                case CRITICAL -> 25;
                case HIGH -> 15;
                case MEDIUM -> 8;
                case LOW -> 3;
                case INFO -> 0;
            };
        }
        return Math.max(0, 100 - penalty);
    }

    public static String summarize(List<ReviewFinding> findings, int filesChanged, int score) {
        if (findings.isEmpty()) {
            return "Quality score " + score + "/100 — no issues detected in the added lines of this pull request.";
        }
        long critical = count(findings, FindingSeverity.CRITICAL);
        long high = count(findings, FindingSeverity.HIGH);
        long medium = count(findings, FindingSeverity.MEDIUM);
        long low = count(findings, FindingSeverity.LOW);
        long info = count(findings, FindingSeverity.INFO);
        long aiFindings = findings.stream().filter(f -> f.getSource() == FindingSource.AI).count();

        StringBuilder summary = new StringBuilder();
        summary.append("Quality score ").append(score).append("/100 based on ")
                .append(findings.size()).append(" finding(s) in ").append(filesChanged).append(" changed file(s): ")
                .append(critical).append(" critical, ")
                .append(high).append(" high, ")
                .append(medium).append(" medium, ")
                .append(low).append(" low, ")
                .append(info).append(" info.");
        if (aiFindings > 0) {
            summary.append(" ").append(aiFindings).append(" finding(s) came from the AI reviewer.");
        }
        return summary.toString();
    }

    private static long count(List<ReviewFinding> findings, FindingSeverity severity) {
        return findings.stream().filter(finding -> finding.getSeverity() == severity).count();
    }
}
