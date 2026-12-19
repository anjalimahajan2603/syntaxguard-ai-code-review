package com.syntaxguard.review.dto;

import com.syntaxguard.review.domain.FindingSeverity;
import com.syntaxguard.review.domain.FindingSource;
import com.syntaxguard.review.domain.ReviewFinding;

import java.util.UUID;

public record FindingResponse(
        UUID id,
        String ruleId,
        String category,
        FindingSeverity severity,
        FindingSource source,
        String filePath,
        Integer lineNumber,
        String title,
        String description,
        String suggestion
) {
    public static FindingResponse from(ReviewFinding finding) {
        return new FindingResponse(
                finding.getId(),
                finding.getRuleId(),
                finding.getCategory(),
                finding.getSeverity(),
                finding.getSource(),
                finding.getFilePath(),
                finding.getLineNumber(),
                finding.getTitle(),
                finding.getDescription(),
                finding.getSuggestion());
    }
}
