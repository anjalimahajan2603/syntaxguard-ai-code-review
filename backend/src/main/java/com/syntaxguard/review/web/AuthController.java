package com.syntaxguard.review.web;

import com.syntaxguard.review.dto.GitHubAuthorizeResponse;
import com.syntaxguard.review.dto.UserResponse;
import com.syntaxguard.review.security.AuthUser;
import com.syntaxguard.review.service.GitHubOAuthService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final GitHubOAuthService gitHubOAuthService;

    public AuthController(GitHubOAuthService gitHubOAuthService) {
        this.gitHubOAuthService = gitHubOAuthService;
    }

    @GetMapping("/github/login")
    public GitHubAuthorizeResponse githubLogin() {
        return new GitHubAuthorizeResponse(gitHubOAuthService.buildAuthorizeUrl());
    }

    @GetMapping("/github/callback")
    public ResponseEntity<Void> githubCallback(@RequestParam(required = false) String code,
                                               @RequestParam(required = false) String state,
                                               @RequestParam(required = false) String error) {
        String redirect;
        if (StringUtils.hasText(error)) {
            redirect = gitHubOAuthService.buildErrorRedirect(error);
        } else if (!StringUtils.hasText(code)) {
            redirect = gitHubOAuthService.buildErrorRedirect("missing_code");
        } else {
            redirect = gitHubOAuthService.handleCallback(code, state);
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, URI.create(redirect).toString())
                .build();
    }

    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal AuthUser principal) {
        return gitHubOAuthService.currentUser(principal.id());
    }
}
