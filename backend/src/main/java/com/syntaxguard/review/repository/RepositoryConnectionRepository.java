package com.syntaxguard.review.repository;

import com.syntaxguard.review.domain.RepositoryConnection;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RepositoryConnectionRepository extends JpaRepository<RepositoryConnection, UUID> {

    List<RepositoryConnection> findByUserIdOrderByConnectedAtDesc(UUID userId);

    @EntityGraph(attributePaths = "user")
    Optional<RepositoryConnection> findByGithubRepoId(Long githubRepoId);

    @EntityGraph(attributePaths = "user")
    Optional<RepositoryConnection> findByIdAndUserId(UUID id, UUID userId);

    boolean existsByGithubRepoId(Long githubRepoId);

    long countByUserIdAndActiveTrue(UUID userId);
}
