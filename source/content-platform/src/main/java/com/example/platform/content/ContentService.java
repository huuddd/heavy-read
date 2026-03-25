package com.example.platform.content;

import com.example.platform.cache.CacheKeyBuilder;
import com.example.platform.cache.CacheService;
import com.example.platform.cache.CachedResult;
import com.example.platform.cache.CacheTtlProperties;
import com.example.platform.cache.HotKeyCoalescer;
import com.example.platform.cache.KeyFanoutCache;
import com.example.platform.cache.StampedeGuard;
import com.example.platform.common.ResourceNotFoundException;
import com.example.platform.content.dto.ContentMetadataResponse;
import com.example.platform.content.dto.ContentResponse;
import com.example.platform.content.dto.CreateContentRequest;
import com.example.platform.user.User;
import com.example.platform.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.TimeUnit;

/**
 * ContentService — Business logic cho content domain + cache-aside pattern.
 *
 * <p>Trách nhiệm:
 * <ul>
 *   <li>Đọc content by ID — cache-aside: Redis → DB fallback</li>
 *   <li>Đọc metadata by content ID — cache-aside: Redis → DB fallback</li>
 *   <li>Tạo content mới — write qua leader DB</li>
 * </ul>
 *
 * <p>Cache-aside flow (task 3.1):
 * <pre>
 *   GET → CacheService.get(key) → HIT: return CachedResult.hit(data)
 *                                → MISS: DB query → CacheService.set(key, data, TTL)
 *                                                 → return CachedResult.miss(data)
 * </pre>
 *
 * <p>Cache key patterns (qua CacheKeyBuilder):
 * <ul>
 *   <li>content:{id} — content detail, TTL 10 phút</li>
 *   <li>metadata:{id} — content metadata, TTL 30 phút</li>
 * </ul>
 *
 * <p>SOLID — Single Responsibility: ContentService xử lý content + cache logic.
 * Feed logic tách sang FeedService (TTL khác, query pattern khác).
 */
@Service
public class ContentService {

    private static final Logger log = LoggerFactory.getLogger(ContentService.class);

    private final ContentRepository contentRepository;
    private final ContentMetadataRepository metadataRepository;
    private final UserRepository userRepository;
    private final CacheService cacheService;
    private final CacheTtlProperties ttlProperties;
    private final HotKeyCoalescer hotKeyCoalescer;
    private final KeyFanoutCache keyFanoutCache;
    private final StampedeGuard stampedeGuard;

    public ContentService(ContentRepository contentRepository,
                          ContentMetadataRepository metadataRepository,
                          UserRepository userRepository,
                          CacheService cacheService,
                          CacheTtlProperties ttlProperties,
                          HotKeyCoalescer hotKeyCoalescer,
                          KeyFanoutCache keyFanoutCache,
                          StampedeGuard stampedeGuard) {
        this.contentRepository = contentRepository;
        this.metadataRepository = metadataRepository;
        this.userRepository = userRepository;
        this.cacheService = cacheService;
        this.ttlProperties = ttlProperties;
        this.hotKeyCoalescer = hotKeyCoalescer;
        this.keyFanoutCache = keyFanoutCache;
        this.stampedeGuard = stampedeGuard;
    }

    /**
     * Lấy content detail by ID — 4 layers bảo vệ cho hot key.
     *
     * <p>Flow (task 3.1 + 4.1 + 4.2 + 4.3):
     * 1. Check Redis qua KeyFanoutCache (hash → 1 shard) → HIT:
     *    a. StampedeGuard: kiểm tra gần expire → async refresh nếu cần
     *    b. Return cached data ngay (kể cả stale trong early window)
     * 2. MISS → HotKeyCoalescer.coalesce(key, dbQuery)
     *    → Winner thread: query DB → fanout SET all shards → return
     *    → Loser threads: chờ CompletableFuture (no duplicate DB queries)
     * 3. Return CachedResult chứa data + HIT/MISS status
     *
     * <p>Defense in depth:
     * <ul>
     *   <li>Layer 1 — StampedeGuard: refresh trước expire → giảm 90%+ stampede</li>
     *   <li>Layer 2 — Fanout: load phân tán 8 Redis shards (÷8 per shard)</li>
     *   <li>Layer 3 — Coalescing: cache miss → 1 DB query (1000x reduction)</li>
     * </ul>
     *
     * @param id Content ID
     * @return CachedResult chứa ContentResponse + CacheStatus
     * @throws ResourceNotFoundException nếu content không tồn tại
     */
    @Transactional(readOnly = true)
    public CachedResult<ContentResponse> getContentById(Long id) {
        String cacheKey = CacheKeyBuilder.content(id);

        // 1. Check Redis cache qua fanout (hash → 1 shard)
        ContentResponse cached = keyFanoutCache.get(cacheKey, ContentResponse.class);
        if (cached != null) {
            // Stampede guard: kiểm tra gần expire → async refresh nếu cần
            // Request hiện tại vẫn trả stale data ngay (zero latency impact)
            long originalTtlSeconds = ttlProperties.getContentDetailMinutes() * 60;
            stampedeGuard.checkAndRefresh(
                    CacheKeyBuilder.content(id) + ":shard:0",
                    originalTtlSeconds,
                    () -> refreshContentCache(id, cacheKey)
            );
            return CachedResult.hit(cached);
        }

        // 2. Cache MISS → coalesce concurrent requests
        // Chỉ 1 thread query DB, các thread khác chờ CompletableFuture
        ContentResponse response = hotKeyCoalescer.coalesce(cacheKey, () -> {
            log.debug("Cache MISS for content:{}, querying DB (coalesced)", id);
            return fetchAndCacheContent(id, cacheKey);
        });

        return CachedResult.miss(response);
    }

    /**
     * Fetch content từ DB và cache vào Redis (fanout all shards).
     * Dùng bởi cả normal cache miss path và stampede guard async refresh.
     */
    private ContentResponse fetchAndCacheContent(Long id, String cacheKey) {
        Content content = contentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Content", id));

        // Lấy author name — tách query giúp cache riêng biệt (content vs user)
        String authorName = userRepository.findById(content.getAuthorId())
                .map(User::getDisplayName)
                .orElse("Unknown");

        ContentResponse result = mapToResponse(content, authorName);

        // Fanout SET → ghi tất cả N shards
        keyFanoutCache.set(cacheKey, result, ttlProperties.getContentDetailMinutes(), TimeUnit.MINUTES);

        return result;
    }

    /**
     * Async refresh content cache — gọi bởi StampedeGuard.
     * Chạy trên background thread, không block request hiện tại.
     */
    private void refreshContentCache(Long id, String cacheKey) {
        try {
            log.debug("StampedeGuard: refreshing content:{} cache", id);
            fetchAndCacheContent(id, cacheKey);
        } catch (Exception e) {
            log.warn("StampedeGuard: refresh failed for content:{}: {}", id, e.getMessage());
        }
    }

    /**
     * Lấy content metadata — cache-aside pattern.
     *
     * <p>Metadata rất ổn định → TTL 30 phút (dài hơn content detail).
     */
    @Transactional(readOnly = true)
    public CachedResult<ContentMetadataResponse> getMetadataByContentId(Long contentId) {
        String cacheKey = CacheKeyBuilder.metadata(contentId);

        // 1. Check Redis cache
        ContentMetadataResponse cached = cacheService.get(cacheKey, ContentMetadataResponse.class);
        if (cached != null) {
            return CachedResult.hit(cached);
        }

        // 2. Cache MISS → query DB
        log.debug("Cache MISS for metadata:{}, querying DB", contentId);

        if (!contentRepository.existsById(contentId)) {
            throw new ResourceNotFoundException("Content", contentId);
        }

        ContentMetadata metadata = metadataRepository.findByContentId(contentId)
                .orElseThrow(() -> new ResourceNotFoundException("ContentMetadata", contentId));

        ContentMetadataResponse response = mapToMetadataResponse(metadata);

        // 3. SET vào Redis cache
        cacheService.set(cacheKey, response, ttlProperties.getMetadataMinutes(), TimeUnit.MINUTES);

        return CachedResult.miss(response);
    }

    /**
     * Tạo content mới + cascade cache invalidation.
     *
     * <p>Write operation — đi qua leader DB (task 2.3).
     *
     * <p>Cache invalidation (task 3.3):
     * Content mới → feed thay đổi (ORDER BY created_at DESC)
     * → xóa tất cả feed page cache (feed:*)
     * → next GET /feed sẽ cache MISS → query MV → fresh data
     *
     * <p>Best-effort: invalidation failure → log warning, KHÔNG block write.
     * TTL backup → stale data tự expire sau 45s (feed TTL).
     */
    @Transactional
    public ContentResponse createContent(CreateContentRequest request) {
        log.info("Creating content: title='{}', authorId={}", request.title(), request.authorId());

        // Verify author tồn tại
        User author = userRepository.findById(request.authorId())
                .orElseThrow(() -> new ResourceNotFoundException("User", request.authorId()));

        Content content = new Content(request.title(), request.body(), request.authorId());
        content = contentRepository.save(content);

        // Tạo metadata mặc định
        ContentMetadata metadata = new ContentMetadata(content.getId(), "general");
        metadata.setWordCount(countWords(request.body()));
        metadata.setReadTimeMinutes(Math.max(1, countWords(request.body()) / 200));
        metadataRepository.save(metadata);

        log.info("Content created: id={}", content.getId());

        // Cache invalidation — cascade delete feed page cache
        // Content mới ảnh hưởng feed ordering → invalidate all feed pages
        cacheService.deleteByPattern(CacheKeyBuilder.feedPattern());

        return mapToResponse(content, author.getDisplayName());
    }

    // -- Private mapping methods --

    private ContentResponse mapToResponse(Content content, String authorName) {
        return new ContentResponse(
                content.getId(),
                content.getTitle(),
                content.getBody(),
                content.getAuthorId(),
                authorName,
                content.getViewCount(),
                content.getStatus(),
                content.getCreatedAt(),
                content.getUpdatedAt()
        );
    }

    private ContentMetadataResponse mapToMetadataResponse(ContentMetadata metadata) {
        return new ContentMetadataResponse(
                metadata.getContentId(),
                metadata.getTags(),
                metadata.getCategory(),
                metadata.getWordCount(),
                metadata.getReadTimeMinutes(),
                metadata.getCreatedAt()
        );
    }

    /**
     * Đếm số từ trong text — dùng cho metadata auto-generation.
     */
    private int countWords(String text) {
        if (text == null || text.isBlank()) return 0;
        return text.trim().split("\\s+").length;
    }
}
