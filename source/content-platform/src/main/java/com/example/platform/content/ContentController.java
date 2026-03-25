package com.example.platform.content;

import com.example.platform.cache.CachedResult;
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
 * <p>X-Cache header (task 3.1): dynamic HIT/MISS từ CachedResult.
 * Service trả CachedResult chứa data + CacheStatus → controller set header.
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
     * Cache strategy: Cache-aside với Redis, TTL 10 phút.
     * Hot key handling (task 4.1+): Request coalescing + key fanout.
     *
     * <p>Response header X-Cache: HIT (từ Redis) | MISS (từ DB, đã cache)
     */
    @GetMapping("/{id}")
    public ResponseEntity<ContentResponse> getContent(@PathVariable Long id) {
        CachedResult<ContentResponse> result = contentService.getContentById(id);
        return ResponseEntity.ok()
                .header("X-Cache", result.status().name())
                .body(result.data());
    }

    /**
     * GET /api/v1/content/{id}/metadata — Đọc metadata nhẹ.
     *
     * <p>Metadata rất ổn định → TTL cache 30 phút.
     * Tách riêng endpoint giúp client chỉ fetch khi cần.
     */
    @GetMapping("/{id}/metadata")
    public ResponseEntity<ContentMetadataResponse> getMetadata(@PathVariable Long id) {
        CachedResult<ContentMetadataResponse> result = contentService.getMetadataByContentId(id);
        return ResponseEntity.ok()
                .header("X-Cache", result.status().name())
                .body(result.data());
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
