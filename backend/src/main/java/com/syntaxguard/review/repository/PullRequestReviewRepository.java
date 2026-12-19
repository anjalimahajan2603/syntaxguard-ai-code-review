package com.syntaxguard.review.repository;

import com.syntaxguard.review.domain.PullRequestReview;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PullRequestReviewRepository extends JpaRepository<PullRequestReview, UUID> {

    List<PullRequestReview> findByRepositoryUserIdOrderByCreatedAtDesc(UUID userId);

    List<PullRequestReview> findByRepositoryUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    List<PullRequestReview> findByRepositoryUserIdAndRepositoryIdOrderByCreatedAtDesc(UUID userId, UUID repositoryId, Pageable pageable);

    Optional<PullRequestReview> findByIdAndRepositoryUserId(UUID id, UUID userId);

    Optional<PullRequestReview> findFirstByRepositoryIdAndPrNumberAndHeadShaOrderByCreatedAtDesc(UUID repositoryId, int prNumber, String headSha);
}
