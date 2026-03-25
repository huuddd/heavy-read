package com.example.platform.feed.dto;

import java.time.OffsetDateTime;

/**
 * FeedItemResponse — DTO cho mỗi item trong feed.
 *
 * <p>Feed item chỉ chứa thông tin summary — KHÔNG chứa body.
 * Client muốn xem chi tiết → gọi GET /api/v1/content/{id}.
 *
 * <p>Denormalized: bao gồm authorName + authorAvatarUrl → client không cần
 * gọi thêm GET /users/{id}/profile cho mỗi item.
 * Trade-off: data có thể stale nếu user đổi tên → acceptable cho feed (eventual consistency).
 */
public record FeedItemResponse(
        Long contentId,
        String title,
        String authorName,
        String authorAvatarUrl,
        Long viewCount,
        OffsetDateTime createdAt
) {
}
