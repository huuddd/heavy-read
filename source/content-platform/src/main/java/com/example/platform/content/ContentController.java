package com.example.platform.content;

import com.example.platform.content.dto.ContentMetadataResponse;
import com.example.platform.content.dto.ContentResponse;
import com.example.platform.content.dto.CreateContentRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * ContentController — REST controller cho content endpoints.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>GET /api/v1/content/{id} — đọc nội dung chính (hot key candidate)</li>
 *   <li>GET /api/v1/content/{id}/metadata — metadata nhẹ, TTL cache dài hơn</li>
 *   <li>POST /api/v1/content — tạo nội dung mới (trigger cache invalidation)</li>
 * </ul>
 *
 * <p>Design pattern: Thin Controller (Clean Architecture).
 * Controller chỉ: parse request → gọi service → trả response + headers.
 * Business logic nằm hoàn toàn ở ContentService.
 *
 * <p>X-Cache header: set MISS từ đầu (chưa có cache).
 * Task 3.1 sẽ set HIT khi response đến từ Redis cache.
 */
@RestController
@RequestMapping("/api/v1/content")
public class ContentController {

    private final ContentService contentService;

    public ContentController(ContentService contentService) {
        this.contentService = contentService;
    }

    /**
     * GET /api/v1/content/{id} — Đọc nội dung chính.
     *
     * <p>Đây là hot key candidate — content viral có thể nhận hàng nghìn req/s.
     * Cache strategy (task 3.1+): Cache-aside với Redis, TTL 10 phút.
     * Hot key handling (task 4.1+): Request coalescing + key fanout.
     *
     * <p>Response header X-Cache: MISS (hiện tại) | HIT (sau task 3.1)
     */
    @GetMapping("/{id}")
    public ResponseEntity<ContentResponse> getContent(@PathVariable Long id) {
        ContentResponse content = contentService.getContentById(id);
        return ResponseEntity.ok()
                // X-Cache header — hiện tại luôn MISS (chưa có cache)
                // Task 3.1 sẽ set HIT khi data đến từ Redis
                .header("X-Cache", "MISS")
                .body(content);
    }

    /**
     * GET /api/v1/content/{id}/metadata — Đọc metadata nhẹ.
     *
     * <p>Metadata rất ổn định → TTL cache dài (30 phút).
     * Tách riêng endpoint giúp client chỉ fetch khi cần,
     * và cache layer có thể tối ưu TTL riêng biệt.
     */
    @GetMapping("/{id}/metadata")
    public ResponseEntity<ContentMetadataResponse> getMetadata(@PathVariable Long id) {
        ContentMetadataResponse metadata = contentService.getMetadataByContentId(id);
        return ResponseEntity.ok()
                .header("X-Cache", "MISS")
                .body(metadata);
    }

    /**
     * POST /api/v1/content — Tạo nội dung mới.
     *
     * <p>Write operation → đi qua leader DB (task 2.3).
     * Sau task 3.3: trigger cache invalidation (delete feed cache keys).
     *
     * <p>@Valid trigger Jakarta Bean Validation trên CreateContentRequest.
     * Validation error → GlobalExceptionHandler trả 400 + field-level messages.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ContentResponse createContent(@Valid @RequestBody CreateContentRequest request) {
        return contentService.createContent(request);
    }
}
