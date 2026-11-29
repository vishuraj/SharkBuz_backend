package com.sharkbuz.shared.security;

import com.sharkbuz.shared.errors.ApiException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

public final class CurrentUser {
    private CurrentUser() {
    }

    public static Optional<AuthPrincipal> get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthPrincipal p) return Optional.of(p);
        return Optional.empty();
    }

    public static AuthPrincipal require() {
        return get().orElseThrow(() -> ApiException.unauthorized("Please sign in to continue"));
    }
}
