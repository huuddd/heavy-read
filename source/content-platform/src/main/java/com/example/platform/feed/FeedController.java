package com.example.platform.feed;

import com.example.platform.cdn.CacheControlService;
import com.example.platform.feed.dto.FeedResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * FeedController — REST controller cho feed endpoint.
 *
 * <p>GET /api/v1/feed — Feed tổng hợp, read-heavy nhất trong hệ thống.
 *
 * <p>Cursor-based pagination:
 * <ul>
 *   <li>Lần đầu: GET /api/v1/feed → trả page 1 + nextCursor</li>
 *   <li>Lần sau: GET /api/v1/feed?cursor={nextCursor} → trả page 2 + nextCursor</li>
 *   <li>Kết thúc: hasMore = false</li>
 * </ul>
 *
 * <p>Tại sao cursor thay vì offset: xem docs/2.1-crud-indexing.md §Pagination Strategy.
 *
 * <p>Feed có TTL cache ngắn nhất (45s) vì content mới liên tục được tạo
 * → stale data trong feed ảnh hưởng UX hơn content detail.
 * Cache-Control (task 5.1): public, max-age=30, s-maxage=45.
 */
@RestController
@RequestMapping("/api/v1/feed")
public class FeedController {

    private final FeedService feedService;
    private final CacheControlService cacheControlService;

    public FeedController(FeedService feedService,
                          CacheControlService cacheControlService) {
        this.feedService = feedService;
        this.cacheControlService = cacheControlService;
    }

    /**
     * GET /api/v1/feed — Lấy feed với cursor-based pagination.
     *
     * <p>Response headers:
     * <ul>
     *   <li>X-Cache: MISS (feed hiện tại chưa dùng CachedResult)</li>
     *   <li>Cache-Control: public, max-age=30, s-maxage=45, stale-while-revalidate=60</li>
     * </ul>
     *
     * @param cursor  ISO-8601 datetime string (optional, null cho trang đầu)
     * @param size    Số items mỗi page (default 20, max 50)
     * @return FeedResponse với items + nextCursor + hasMore
     */
    @GetMapping
    public ResponseEntity<FeedResponse> getFeed(
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer size) {

        OffsetDateTime cursorDateTime = null;
        if (cursor != null && !cursor.isBlank()) {
            cursorDateTime = OffsetDateTime.parse(cursor);
        }

        FeedResponse feed = feedService.getFeed(cursorDateTime, size);
        return ResponseEntity.ok()
                .header("X-Cache", "MISS")
                .header(HttpHeaders.CACHE_CONTROL, cacheControlService.feed())
                .body(feed);
    }
}
