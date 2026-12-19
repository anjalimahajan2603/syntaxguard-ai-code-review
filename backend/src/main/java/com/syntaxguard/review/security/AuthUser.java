package com.syntaxguard.review.security;

import com.syntaxguard.review.domain.AppUser;
import com.syntaxguard.review.domain.Role;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public class AuthUser implements UserDetails {

    private final UUID id;
    private final String login;
    private final Role role;

    public AuthUser(UUID id, String login, Role role) {
        this.id = id;
        this.login = login;
        this.role = role;
    }

    public static AuthUser from(AppUser user) {
        return new AuthUser(user.getId(), user.getLogin(), user.getRole());
    }

    public UUID id() {
        return id;
    }

    public String login() {
        return login;
    }

    public Role role() {
        return role;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() {
        return "";
    }

    @Override
    public String getUsername() {
        return id.toString();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }
}
