package com.example.platform.user.dto;

import jakarta.validation.constraints.Size;

/**
 * UpdateProfileRequest — DTO cho PUT /api/v1/users/{id}/profile.
 *
 * <p>Tất cả field optional (nullable) — chỉ update field được gửi.
 * Partial update pattern: client gửi field nào thì update field đó.
 *
 * <p>Write operation này trigger:
 * 1. DB trigger fn_bump_user_version → version++ (task 1.2)
 * 2. Cache invalidation → delete old cache key (task 3.3)
 * 3. Cache versioning → new key user:{id}:v{newVersion}:profile (task 4.4)
 */
public record UpdateProfileRequest(
        @Size(max = 100, message = "Display name must be <= 100 characters")
        String displayName,

        String bio,

        @Size(max = 500, message = "Avatar URL must be <= 500 characters")
        String avatarUrl
) {
}
