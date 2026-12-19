package com.syntaxguard.review.web;

import com.syntaxguard.review.dto.DashboardResponse;
import com.syntaxguard.review.security.AuthUser;
import com.syntaxguard.review.service.ReviewService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final ReviewService reviewService;

    public DashboardController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping
    public DashboardResponse dashboard(@AuthenticationPrincipal AuthUser principal) {
        return reviewService.dashboard(principal);
    }
}
