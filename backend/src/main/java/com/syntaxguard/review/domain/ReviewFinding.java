package com.syntaxguard.review.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "review_findings")
public class ReviewFinding {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "review_id", nullable = false)
    private PullRequestReview review;

    @Column(name = "rule_id", nullable = false, length = 60)
    private String ruleId;

    @Column(nullable = false, length = 30)
    private String category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FindingSeverity severity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private FindingSource source;

    @Column(name = "file_path", length = 500)
    private String filePath;

    @Column(name = "line_number")
    private Integer lineNumber;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 4000)
    private String description;

    @Column(length = 1000)
    private String suggestion;

    protected ReviewFinding() {
    }

    public ReviewFinding(String ruleId, String category, FindingSeverity severity, FindingSource source,
                         String filePath, Integer lineNumber, String title, String description, String suggestion) {
        this.ruleId = ruleId;
        this.category = category;
        this.severity = severity;
        this.source = source;
        this.filePath = filePath;
        this.lineNumber = lineNumber;
        this.title = title;
        this.description = description;
        this.suggestion = suggestion;
    }

    public UUID getId() {
        return id;
    }

    public PullRequestReview getReview() {
        return review;
    }

    public void setReview(PullRequestReview review) {
        this.review = review;
    }

    public String getRuleId() {
        return ruleId;
    }

    public String getCategory() {
        return category;
    }

    public FindingSeverity getSeverity() {
        return severity;
    }

    public FindingSource getSource() {
        return source;
    }

    public String getFilePath() {
        return filePath;
    }

    public Integer getLineNumber() {
        return lineNumber;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getSuggestion() {
        return suggestion;
    }
}
