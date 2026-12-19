package com.syntaxguard.review.web;

import com.syntaxguard.review.dto.ReviewDetailResponse;
import com.syntaxguard.review.dto.ReviewSummaryResponse;
import com.syntaxguard.review.security.AuthUser;
import com.syntaxguard.review.service.ReviewService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/reviews")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping
    public List<ReviewSummaryResponse> listReviews(@AuthenticationPrincipal AuthUser principal,
                                                   @RequestParam(required = false) UUID repositoryId,
                                                   @RequestParam(defaultValue = "50") int limit) {
        return reviewService.listReviews(principal, repositoryId, limit);
    }

    @GetMapping("/{reviewId}")
    public ReviewDetailResponse getReview(@AuthenticationPrincipal AuthUser principal,
                                          @PathVariable UUID reviewId) {
        return reviewService.getReview(reviewId, principal);
    }
}
