package com.syntaxguard.review.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ConnectRepositoryRequest(
        @NotBlank @Size(max = 100)
        @Pattern(regexp = "[A-Za-z0-9_.-]+", message = "owner contains unsupported characters") String owner,
        @NotBlank @Size(max = 150)
        @Pattern(regexp = "[A-Za-z0-9_.-]+", message = "name contains unsupported characters") String name
) {
}
