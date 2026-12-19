package com.syntaxguard.review.dto;

import com.syntaxguard.review.domain.AppUser;
import com.syntaxguard.review.domain.Role;

import java.time.Instant;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String login,
        String name,
        String email,
        String avatarUrl,
        Role role,
        Instant createdAt
) {
    public static UserResponse from(AppUser user) {
        return new UserResponse(user.getId(), user.getLogin(), user.getName(), user.getEmail(),
                user.getAvatarUrl(), user.getRole(), user.getCreatedAt());
    }
}
