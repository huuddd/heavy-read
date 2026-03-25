package com.example.platform.feed;

import com.example.platform.content.Content;
import com.example.platform.content.ContentRepository;
import com.example.platform.feed.dto.FeedItemResponse;
import com.example.platform.feed.dto.FeedResponse;
import com.example.platform.user.User;
import com.example.platform.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * FeedService — Business logic cho feed endpoint.
 *
 * <p>Feed là endpoint read-heavy nhất trong hệ thống:
 * <ul>
 *   <li>Join content + user data → denormalized response</li>
 *   <li>Sort by created_at DESC → cần index</li>
 *   <li>Cursor-based pagination → O(log n) cho mọi page</li>
 *   <li>TTL cache ngắn nhất (45s) vì data stale nhanh</li>
 * </ul>
 *
 * <p>Tách riêng khỏi ContentService vì:
 * <ul>
 *   <li>TTL cache khác (45s vs 10 phút) — task 3.2</li>
 *   <li>Feed cần materialized view — task 2.2</li>
 *   <li>Query pattern khác (list + join vs single lookup)</li>
 * </ul>
 *
 * <p>SOLID — Single Responsibility: FeedService chỉ xử lý feed generation.
 * Task 2.2 sẽ refactor query từ JOIN sang materialized view.
 */
@Service
public class FeedService {

    private static final Logger log = LoggerFactory.getLogger(FeedService.class);

    /**
     * Default page size cho feed — 20 items.
     * Configurable qua request param, max 50 để tránh response quá lớn.
     */
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;

    private final ContentRepository contentRepository;
    private final UserRepository userRepository;

    public FeedService(ContentRepository contentRepository,
                       UserRepository userRepository) {
        this.contentRepository = contentRepository;
        this.userRepository = userRepository;
    }

    /**
     * Lấy feed với cursor-based pagination.
     *
     * <p>Cursor = createdAt của item cuối page trước.
     * Lần đầu: cursor = null → lấy latest content.
     * Lần sau: cursor = nextCursor từ response trước.
     *
     * <p>Flow hiện tại (chưa có cache, chưa có materialized view):
     * 1. Query contents bằng cursor + LIMIT
     * 2. Batch load authors (tránh N+1 query)
     * 3. Map to FeedItemResponse
     * 4. Tính nextCursor từ item cuối cùng
     *
     * <p>Flow sau task 2.2: query từ materialized view (không JOIN).
     * <p>Flow sau task 3.1: check Redis cache trước khi query.
     *
     * @param cursor  createdAt cursor (null cho trang đầu)
     * @param size    số items mỗi page (default 20, max 50)
     * @return FeedResponse với cursor-based pagination
     */
    @Transactional(readOnly = true)
    public FeedResponse getFeed(OffsetDateTime cursor, Integer size) {
        int pageSize = normalizePageSize(size);

        log.debug("Fetching feed: cursor={}, size={}", cursor, pageSize);

        // Fetch 1 record thừa để xác định hasMore
        // VD: size = 20 → fetch 21 → nếu được 21 row → hasMore = true, trả 20 row
        int fetchSize = pageSize + 1;

        List<Content> contents;
        if (cursor == null) {
            // Trang đầu — không có cursor
            contents = contentRepository.findPublishedLatest(PageRequest.of(0, fetchSize));
        } else {
            // Trang tiếp — dùng cursor
            contents = contentRepository.findPublishedBeforeCursor(cursor, PageRequest.of(0, fetchSize));
        }

        // Xác định hasMore
        boolean hasMore = contents.size() > pageSize;
        if (hasMore) {
            contents = contents.subList(0, pageSize);
        }

        // Batch load authors — tránh N+1 query problem
        // Thay vì gọi findById cho mỗi content.authorId (N queries),
        // collect tất cả authorIds → 1 query findAllById → O(1) thay vì O(N)
        List<Long> authorIds = contents.stream()
                .map(Content::getAuthorId)
                .distinct()
                .collect(Collectors.toList());

        Map<Long, User> authorMap = userRepository.findAllById(authorIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));

        // Map to DTOs
        List<FeedItemResponse> items = contents.stream()
                .map(content -> {
                    User author = authorMap.get(content.getAuthorId());
                    return new FeedItemResponse(
                            content.getId(),
                            content.getTitle(),
                            author != null ? author.getDisplayName() : "Unknown",
                            author != null ? author.getAvatarUrl() : "",
                            content.getViewCount(),
                            content.getCreatedAt()
                    );
                })
                .collect(Collectors.toList());

        // Tính nextCursor = createdAt của item cuối cùng
        String nextCursor = null;
        if (hasMore && !items.isEmpty()) {
            FeedItemResponse lastItem = items.get(items.size() - 1);
            nextCursor = lastItem.createdAt().toString();
        }

        log.debug("Feed returned: {} items, hasMore={}", items.size(), hasMore);

        return new FeedResponse(items, nextCursor, hasMore, items.size());
    }

    /**
     * Normalize page size: default 20, max 50, min 1.
     */
    private int normalizePageSize(Integer size) {
        if (size == null || size < 1) return DEFAULT_PAGE_SIZE;
        return Math.min(size, MAX_PAGE_SIZE);
    }
}
