package com.syntaxguard.review.repository;

import com.syntaxguard.review.domain.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<AppUser, UUID> {

    Optional<AppUser> findByGithubId(Long githubId);
}
