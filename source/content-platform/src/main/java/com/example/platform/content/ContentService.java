package com.example.platform.content;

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

/**
 * ContentService — Business logic cho content domain.
 *
 * <p>Trách nhiệm:
 * <ul>
 *   <li>Đọc content by ID — GET /api/v1/content/{id}</li>
 *   <li>Đọc metadata by content ID — GET /api/v1/content/{id}/metadata</li>
 *   <li>Tạo content mới — POST /api/v1/content</li>
 * </ul>
 *
 * <p>Design decisions:
 * <ul>
 *   <li>@Transactional(readOnly = true) cho read methods — hint cho JPA flush mode
 *       + chuẩn bị cho read replica routing (task 2.3)</li>
 *   <li>Entity → DTO mapping trong service layer (không ở controller)
 *       vì service biết domain logic, controller chỉ biết HTTP</li>
 *   <li>Cache sẽ được thêm ở đây (task 3.1) — service là điểm chèn cache tự nhiên</li>
 * </ul>
 *
 * <p>SOLID — Single Responsibility: ContentService chỉ xử lý content.
 * Feed logic tách sang FeedService (TTL cache khác, query pattern khác).
 */
@Service
public class ContentService {

    private static final Logger log = LoggerFactory.getLogger(ContentService.class);

    private final ContentRepository contentRepository;
    private final ContentMetadataRepository metadataRepository;
    private final UserRepository userRepository;

    public ContentService(ContentRepository contentRepository,
                          ContentMetadataRepository metadataRepository,
                          UserRepository userRepository) {
        this.contentRepository = contentRepository;
        this.metadataRepository = metadataRepository;
        this.userRepository = userRepository;
    }

    /**
     * Lấy content detail by ID.
     *
     * <p>Flow hiện tại (chưa có cache):
     * Request → DB query (findById) → map to DTO → response
     *
     * <p>Flow sau task 3.1 (có cache):
     * Request → Check Redis → HIT: return → MISS: DB query → SET Redis → return
     *
     * @param id Content ID
     * @return ContentResponse DTO
     * @throws ResourceNotFoundException nếu content không tồn tại
     */
    @Transactional(readOnly = true)
    public ContentResponse getContentById(Long id) {
        log.debug("Fetching content by id: {}", id);

        Content content = contentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Content", id));

        // Lấy author name — join logic ở service layer thay vì DB JOIN
        // Tại sao: tách query giúp cache riêng biệt (content cache vs user cache)
        String authorName = userRepository.findById(content.getAuthorId())
                .map(User::getDisplayName)
                .orElse("Unknown");

        return mapToResponse(content, authorName);
    }

    /**
     * Lấy content metadata by content ID.
     *
     * <p>Metadata có TTL cache dài hơn (30 phút) vì rất ổn định.
     * Tách riêng endpoint giúp client chỉ fetch khi cần.
     */
    @Transactional(readOnly = true)
    public ContentMetadataResponse getMetadataByContentId(Long contentId) {
        log.debug("Fetching metadata for content: {}", contentId);

        // Verify content tồn tại
        if (!contentRepository.existsById(contentId)) {
            throw new ResourceNotFoundException("Content", contentId);
        }

        ContentMetadata metadata = metadataRepository.findByContentId(contentId)
                .orElseThrow(() -> new ResourceNotFoundException("ContentMetadata", contentId));

        return mapToMetadataResponse(metadata);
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
