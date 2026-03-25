package com.example.platform.content;

import com.example.platform.cache.CachedResult;
import com.example.platform.cdn.CacheControlService;
import com.example.platform.cdn.SignedUrlService;
import com.example.platform.content.dto.ContentMetadataResponse;
import com.example.platform.content.dto.ContentResponse;
import com.example.platform.content.dto.CreateContentRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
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
 *   <li>POST /api/v1/content/{id}/sign — tạo signed URL cho content (task 5.1)</li>
 * </ul>
 *
 * <p>Design pattern: Thin Controller (Clean Architecture).
 * Controller chỉ: parse request → gọi service → trả response + headers.
 * Business logic nằm hoàn toàn ở ContentService.
 *
 * <p>X-Cache header (task 3.1): dynamic HIT/MISS từ CachedResult.
 * Cache-Control header (task 5.1): per content type strategy.
 * Service trả CachedResult chứa data + CacheStatus → controller set header.
 */
@RestController
@RequestMapping("/api/v1/content")
public class ContentController {

    private final ContentService contentService;
    private final CacheControlService cacheControlService;
    private final SignedUrlService signedUrlService;

    public ContentController(ContentService contentService,
                             CacheControlService cacheControlService,
                             SignedUrlService signedUrlService) {
        this.contentService = contentService;
        this.cacheControlService = cacheControlService;
        this.signedUrlService = signedUrlService;
    }

    /**
     * GET /api/v1/content/{id} — Đọc nội dung chính.
     *
     * <p>Đây là hot key candidate — content viral có thể nhận hàng nghìn req/s.
     * Cache strategy: Cache-aside với Redis, TTL 10 phút.
     * Hot key handling (task 4.1+): Request coalescing + key fanout.
     *
     * <p>Response headers:
     * <ul>
     *   <li>X-Cache: HIT (từ Redis) | MISS (từ DB, đã cache)</li>
     *   <li>Cache-Control: public, max-age=300, s-maxage=600, stale-while-revalidate=3600</li>
     *   <li>ETag: "v{contentId}" — cho conditional GET (304 Not Modified)</li>
     * </ul>
     */
    @GetMapping("/{id}")
    public ResponseEntity<ContentResponse> getContent(@PathVariable Long id) {
        CachedResult<ContentResponse> result = contentService.getContentById(id);
        return ResponseEntity.ok()
                .header("X-Cache", result.status().name())
                .header(HttpHeaders.CACHE_CONTROL, cacheControlService.contentDetail())
                .header(HttpHeaders.ETAG, "\"content-" + id + "\"")
                .body(result.data());
    }

    /**
     * GET /api/v1/content/{id}/metadata — Đọc metadata nhẹ.
     *
     * <p>Metadata rất ổn định → TTL cache 30 phút.
     * Cache-Control: public, max-age=1800, s-maxage=3600.
     * Tách riêng endpoint giúp client chỉ fetch khi cần.
     */
    @GetMapping("/{id}/metadata")
    public ResponseEntity<ContentMetadataResponse> getMetadata(@PathVariable Long id) {
        CachedResult<ContentMetadataResponse> result = contentService.getMetadataByContentId(id);
        return ResponseEntity.ok()
                .header("X-Cache", result.status().name())
                .header(HttpHeaders.CACHE_CONTROL, cacheControlService.contentMetadata())
                .body(result.data());
    }

    /**
     * POST /api/v1/content — Tạo nội dung mới.
     *
     * <p>Write operation → đi qua leader DB (task 2.3).
     * Sau task 3.3: trigger cache invalidation (delete feed cache keys).
     * Cache-Control: no-store — write operations KHÔNG BAO GIỜ cache.
     *
     * <p>@Valid trigger Jakarta Bean Validation trên CreateContentRequest.
     * Validation error → GlobalExceptionHandler trả 400 + field-level messages.
     */
    @PostMapping
    public ResponseEntity<ContentResponse> createContent(@Valid @RequestBody CreateContentRequest request) {
        ContentResponse response = contentService.createContent(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.CACHE_CONTROL, cacheControlService.noStore())
                .body(response);
    }

    /**
     * POST /api/v1/content/{id}/sign — Tạo signed URL cho content.
     *
     * <p>Signed URL = HMAC-SHA256 signature + expiry timestamp.
     * Client dùng signed URL để access content qua CDN.
     * URL hết hạn → 403 Forbidden.
     *
     * <p>Trong production: endpoint này cần authentication middleware.
     */
    @PostMapping("/{id}/sign")
    public ResponseEntity<SignedUrlService.SignedUrlResult> signContent(@PathVariable Long id) {
        SignedUrlService.SignedUrlResult result = signedUrlService.generateSignedUrl(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, cacheControlService.noStore())
                .body(result);
    }
}
