package com.example.platform.cache;

/**
 * CacheStatus — Enum biểu diễn cache hit/miss cho response header X-Cache.
 *
 * <p>Dùng trong service layer để trả kết quả cache lookup cho controller.
 * Controller set header X-Cache: HIT hoặc X-Cache: MISS.
 *
 * <p>Tại sao enum thay vì boolean:
 * <ul>
 *   <li>Extensible: có thể thêm BYPASS, STALE, REFRESH sau này</li>
 *   <li>Self-documenting: CacheStatus.HIT rõ nghĩa hơn true/false</li>
 *   <li>toString() trả "HIT"/"MISS" — dùng trực tiếp cho header value</li>
 * </ul>
 */
public enum CacheStatus {

    /** Data đến từ cache (Redis) — fast path */
    HIT,

    /** Data đến từ database — slow path, đã cache cho request tiếp */
    MISS
}
