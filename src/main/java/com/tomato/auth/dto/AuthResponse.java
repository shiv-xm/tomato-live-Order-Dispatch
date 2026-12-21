package com.tomato.auth.dto;

import com.tomato.common.security.UserRole;

import java.util.UUID;

public record AuthResponse(
        String token,
        String tokenType,
        long expiresIn,
        UUID userId,
        UUID actorId,
        String name,
        String email,
        UserRole role
) {
}

