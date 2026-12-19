package com.syntaxguard.review.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record TriggerReviewRequest(
        @NotNull @Min(1) Integer prNumber
) {
}
