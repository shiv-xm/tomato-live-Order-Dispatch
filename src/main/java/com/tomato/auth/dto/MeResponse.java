package com.tomato.auth.dto;

import com.tomato.common.security.UserRole;

import java.time.Instant;
import java.util.UUID;

public record MeResponse(
        UUID userId,
        UUID actorId,
        String name,
        String email,
        UserRole role,
        Instant createdAt
) {
}

