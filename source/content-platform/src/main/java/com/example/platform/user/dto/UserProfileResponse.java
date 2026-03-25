package com.example.platform.user.dto;

import java.time.OffsetDateTime;

/**
 * UserProfileResponse — DTO trả về cho GET /api/v1/users/{id}/profile.
 *
 * <p>Bao gồm version field — client có thể dùng để detect stale cache.
 * Cache key sẽ là: user:{id}:v{version}:profile (task 4.4).
 */
public record UserProfileResponse(
        Long id,
        String username,
        String displayName,
        String bio,
        String avatarUrl,
        Integer version,
        OffsetDateTime createdAt
) {
}
