package com.tomato.common.security;

import java.util.UUID;

public record AuthenticatedUser(
        UUID userId,
        String email,
        UserRole role,
        UUID actorId
) {
    public boolean isAdmin() {
        return role == UserRole.ADMIN;
    }
}

