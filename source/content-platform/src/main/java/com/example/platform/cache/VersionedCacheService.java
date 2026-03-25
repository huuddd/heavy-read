package com.example.platform.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * VersionedCacheService — Cache read/write với versioned key để tránh race condition.
 *
 * <p>Vấn đề giải quyết: 2 concurrent PUT cùng user →
 * delete-on-write có race condition window (Thread A SET stale data SAU Thread B).
 *
 * <p>Giải pháp: mỗi version = unique cache key:
 * <pre>
 *   user:7:v3:profile   ← version 3
 *   user:7:v4:profile   ← version 4 (sau update)
 *
 *   Reader luôn build key theo latest version từ DB → luôn đọc data đúng.
 *   Keys cũ (orphaned) tự expire theo TTL → self-cleaning.
 * </pre>
 *
 * <p>Tại sao class riêng thay vì thêm vào CacheService:
 * <ul>
 *   <li>CacheService: generic Redis I/O, không biết version</li>
 *   <li>VersionedCacheService: biết version logic, delegate I/O cho CacheService</li>
 *   <li>SOLID — Single Responsibility: tách concern version ra khỏi Redis I/O</li>
 * </ul>
 *
 * <p>Design pattern: Decorator — wrap CacheService, thêm version-aware logic.
 */
@Service
public class VersionedCacheService {

    private static final Logger log = LoggerFactory.getLogger(VersionedCacheService.class);

    private final CacheService cacheService;

    public VersionedCacheService(CacheService cacheService) {
        this.cacheService = cacheService;
    }

    /**
     * Đọc cache với versioned key.
     *
     * <p>Flow:
     * 1. Caller cung cấp version (từ lightweight DB query)
     * 2. Build versioned key: user:{id}:v{version}:profile
     * 3. GET từ Redis
     *
     * @param versionedKey Versioned cache key (từ CacheKeyBuilder.versionedUserProfile)
     * @param type         Target class
     * @param <T>          Return type
     * @return Cached value hoặc null nếu miss
     */
    public <T> T get(String versionedKey, Class<T> type) {
        return cacheService.get(versionedKey, type);
    }

    /**
     * Ghi cache với versioned key.
     *
     * <p>Write path (sau DB update):
     * 1. DB trigger bump version (v3 → v4)
     * 2. SET "user:7:v4:profile" = newData, TTL=3min
     * 3. "user:7:v3:profile" orphaned → tự expire theo TTL
     *
     * <p>Proactive populate: SET new versioned key ngay sau write
     * → next read sẽ HIT (warm cache immediately).
     *
     * @param versionedKey Versioned cache key
     * @param value        Object cần cache
     * @param ttl          Time-to-live
     * @param timeUnit     Time unit
     */
    public void set(String versionedKey, Object value, long ttl, TimeUnit timeUnit) {
        cacheService.set(versionedKey, value, ttl, timeUnit);
        log.debug("Versioned cache SET: {}", versionedKey);
    }

    /**
     * Xóa versioned cache key — dùng khi cần explicit invalidation.
     *
     * <p>Thường KHÔNG cần gọi: orphaned keys tự expire.
     * Chỉ dùng khi cần immediate invalidation (ví dụ: delete user).
     *
     * @param versionedKey Versioned cache key
     * @return true nếu key tồn tại và đã xóa
     */
    public boolean delete(String versionedKey) {
        return cacheService.delete(versionedKey);
    }
}
