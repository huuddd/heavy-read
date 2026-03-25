package com.example.platform.content;

import com.example.platform.cache.CacheKeyBuilder;
import com.example.platform.cache.CacheService;
import com.example.platform.cache.CachedResult;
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

    /** TTL cho content detail cache — 10 phút (sẽ extract thành config ở task 3.2) */
    private static final long CONTENT_CACHE_TTL_MINUTES = 10;

    /** TTL cho metadata cache — 30 phút (metadata ổn định, thay đổi rất ít) */
    private static final long METADATA_CACHE_TTL_MINUTES = 30;

    private final ContentRepository contentRepository;
    private final ContentMetadataRepository metadataRepository;
    private final UserRepository userRepository;
    private final CacheService cacheService;

    public ContentService(ContentRepository contentRepository,
                          ContentMetadataRepository metadataRepository,
                          UserRepository userRepository,
                          CacheService cacheService) {
        this.contentRepository = contentRepository;
        this.metadataRepository = metadataRepository;
        this.userRepository = userRepository;
        this.cacheService = cacheService;
    }

    /**
     * Lấy content detail by ID — cache-aside pattern.
     *
     * <p>Flow:
     * 1. Check Redis (key = content:{id}) → HIT: return immediately
     * 2. MISS: query PostgreSQL follower (via @Transactional readOnly)
     * 3. SET vào Redis với TTL 10 phút
     * 4. Return CachedResult chứa data + HIT/MISS status
     *
     * <p>Controller dùng CachedResult.status() để set X-Cache header.
     *
     * @param id Content ID
     * @return CachedResult chứa ContentResponse + CacheStatus
     * @throws ResourceNotFoundException nếu content không tồn tại
     */
    @Transactional(readOnly = true)
    public CachedResult<ContentResponse> getContentById(Long id) {
        String cacheKey = CacheKeyBuilder.content(id);

        // 1. Check Redis cache
        ContentResponse cached = cacheService.get(cacheKey, ContentResponse.class);
        if (cached != null) {
            return CachedResult.hit(cached);
        }

        // 2. Cache MISS → query DB
        log.debug("Cache MISS for content:{}, querying DB", id);

        Content content = contentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Content", id));

        // Lấy author name — tách query giúp cache riêng biệt (content vs user)
        String authorName = userRepository.findById(content.getAuthorId())
                .map(User::getDisplayName)
                .orElse("Unknown");

        ContentResponse response = mapToResponse(content, authorName);

        // 3. SET vào Redis cache
        cacheService.set(cacheKey, response, CONTENT_CACHE_TTL_MINUTES, TimeUnit.MINUTES);

        return CachedResult.miss(response);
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
        cacheService.set(cacheKey, response, METADATA_CACHE_TTL_MINUTES, TimeUnit.MINUTES);

        return CachedResult.miss(response);
    }

    /**
     * Tạo content mới.
     *
     * <p>Write operation — đi qua leader DB (task 2.3).
     * Sau task 3.3: trigger cache invalidation (delete feed cache keys).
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

        // TODO (task 3.3): Cache invalidation — delete feed cache keys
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
