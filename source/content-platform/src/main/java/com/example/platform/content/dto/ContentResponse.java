package com.example.platform.content.dto;

import java.time.OffsetDateTime;

/**
 * ContentResponse — DTO trả về cho GET /api/v1/content/{id}.
 *
 * <p>Dùng Java Record (Java 17+) thay vì class vì:
 * <ul>
 *   <li>Immutable by default — thread-safe, phù hợp cache serialization</li>
 *   <li>Tự generate equals/hashCode/toString — giảm boilerplate</li>
 *   <li>Compact syntax — DTO chỉ cần chứa data, không cần behavior</li>
 * </ul>
 *
 * <p>Design: KHÔNG expose entity trực tiếp ra API (DTO Pattern).
 * Entity thay đổi schema DB → DTO giữ API contract ổn định.
 * Thêm authorName (join từ users) — client không cần gọi thêm API.
 */
public record ContentResponse(
        Long id,
        String title,
        String body,
        Long authorId,
        String authorName,
        Long viewCount,
        String status,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
