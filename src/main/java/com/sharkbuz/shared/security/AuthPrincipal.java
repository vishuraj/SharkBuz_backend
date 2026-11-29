package com.sharkbuz.shared.security;

import java.util.Set;
import java.util.UUID;

public record AuthPrincipal(UUID id, String email, String name, Set<Role> roles) {
    public boolean has(Role role) {
        return roles.contains(role);
    }

    public boolean isStaff() {
        return roles.stream().anyMatch(Role.STAFF::contains);
    }
}
