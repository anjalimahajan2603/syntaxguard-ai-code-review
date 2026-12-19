package com.syntaxguard.review.web;

import com.syntaxguard.review.dto.ConnectRepositoryRequest;
import com.syntaxguard.review.dto.GitHubPullRequestResponse;
import com.syntaxguard.review.dto.GitHubRepoResponse;
import com.syntaxguard.review.dto.RepositoryResponse;
import com.syntaxguard.review.dto.ReviewSummaryResponse;
import com.syntaxguard.review.dto.TriggerReviewRequest;
import com.syntaxguard.review.security.AuthUser;
import com.syntaxguard.review.service.RepositoryService;
import com.syntaxguard.review.service.ReviewTriggerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/repositories")
public class RepositoryController {

    private final RepositoryService repositoryService;
    private final ReviewTriggerService reviewTriggerService;

    public RepositoryController(RepositoryService repositoryService, ReviewTriggerService reviewTriggerService) {
        this.repositoryService = repositoryService;
        this.reviewTriggerService = reviewTriggerService;
    }

    @GetMapping
    public List<RepositoryResponse> listMine(@AuthenticationPrincipal AuthUser principal) {
        return repositoryService.listMine(principal);
    }

    @PostMapping
    public ResponseEntity<RepositoryResponse> connect(@AuthenticationPrincipal AuthUser principal,
                                                      @Valid @RequestBody ConnectRepositoryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repositoryService.connect(principal, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> disconnect(@AuthenticationPrincipal AuthUser principal, @PathVariable UUID id) {
        repositoryService.disconnect(id, principal);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/github/available")
    public List<GitHubRepoResponse> availableRepositories(@AuthenticationPrincipal AuthUser principal) {
        return repositoryService.availableRepositories(principal);
    }

    @GetMapping("/{id}/pulls")
    public List<GitHubPullRequestResponse> listPullRequests(@AuthenticationPrincipal AuthUser principal,
                                                            @PathVariable UUID id) {
        return repositoryService.listOpenPullRequests(principal, id);
    }

    @PostMapping("/{id}/reviews")
    public ResponseEntity<ReviewSummaryResponse> triggerReview(@AuthenticationPrincipal AuthUser principal,
                                                               @PathVariable UUID id,
                                                               @Valid @RequestBody TriggerReviewRequest request) {
        ReviewSummaryResponse review = reviewTriggerService.triggerFromApi(principal, id, request.prNumber());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(review);
    }
}
