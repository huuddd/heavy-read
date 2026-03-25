package com.example.platform.feed.dto;

import java.util.List;

/**
 * FeedResponse — DTO wrapper cho feed endpoint với cursor-based pagination.
 *
 * <p>Cursor-based pagination thay vì offset-based vì:
 * <ul>
 *   <li>O(log n) cho mọi page (offset phải skip N rows → O(n) cho page N)</li>
 *   <li>Stable khi data thay đổi liên tục (offset gây duplicate/miss)</li>
 *   <li>Feed là infinite scroll — không cần jump to page N</li>
 * </ul>
 *
 * <p>nextCursor: giá trị createdAt của item cuối cùng trong page hiện tại.
 * Client gửi lại cursor ở request tiếp theo để lấy page kế.
 */
public record FeedResponse(
        List<FeedItemResponse> items,
        String nextCursor,
        boolean hasMore,
        int size
) {
}
