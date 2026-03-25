package com.example.platform.content.dto;

import java.time.OffsetDateTime;

/**
 * ContentMetadataResponse — DTO trả về cho GET /api/v1/content/{id}/metadata.
 *
 * <p>Metadata nhẹ, thay đổi ít → TTL cache dài hơn content detail (30 phút vs 10 phút).
 * Tách riêng response giúp client chỉ fetch data cần thiết.
 */
public record ContentMetadataResponse(
        Long contentId,
        String[] tags,
        String category,
        Integer wordCount,
        Integer readTimeMinutes,
        OffsetDateTime createdAt
) {
}
