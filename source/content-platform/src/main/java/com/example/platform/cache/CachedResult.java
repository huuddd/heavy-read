package com.example.platform.cache;

/**
 * CachedResult — Generic wrapper chứa data + cache status (HIT/MISS).
 *
 * <p>Service trả CachedResult cho controller → controller biết set X-Cache header.
 *
 * <p>Dùng Java Record (immutable) — phù hợp vì:
 * <ul>
 *   <li>Chỉ chứa data + status, không có behavior</li>
 *   <li>Immutable → thread-safe</li>
 *   <li>Generic → reuse cho ContentResponse, UserProfileResponse, etc.</li>
 * </ul>
 *
 * @param <T> Kiểu data (ContentResponse, UserProfileResponse, ...)
 */
public record CachedResult<T>(
        T data,
        CacheStatus status
) {
    /**
     * Factory method — tạo CachedResult với status HIT.
     */
    public static <T> CachedResult<T> hit(T data) {
        return new CachedResult<>(data, CacheStatus.HIT);
    }

    /**
     * Factory method — tạo CachedResult với status MISS.
     */
    public static <T> CachedResult<T> miss(T data) {
        return new CachedResult<>(data, CacheStatus.MISS);
    }
}
