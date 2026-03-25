package com.example.platform.cache;

/**
 * CacheKeyBuilder — Centralized utility tạo cache key cho toàn bộ hệ thống.
 *
 * <p>Tại sao cần class riêng thay vì hardcode string:
 * <ul>
 *   <li>Single source of truth: tất cả cache key patterns ở 1 file</li>
 *   <li>Consistent format: "domain:id" hoặc "domain:id:sub" — không ai viết sai</li>
 *   <li>Grep-friendly: tìm nhanh toàn bộ cache key patterns</li>
 *   <li>Version-ready: task 4.4 thêm version vào key → chỉ sửa class này</li>
 * </ul>
 *
 * <p>Key format convention:
 * <pre>
 *   content:{id}           → GET /api/v1/content/{id}
 *   metadata:{contentId}   → GET /api/v1/content/{id}/metadata
 *   user:{id}:profile      → GET /api/v1/users/{id}/profile
 *   feed:page:{cursor}     → GET /api/v1/feed (task 3.2)
 * </pre>
 *
 * <p>Design pattern: Utility class (final, private constructor, all static methods).
 * Clean Code: KHÔNG hardcode magic strings — extract thành named methods.
 */
public final class CacheKeyBuilder {

    /** Prefix cho content detail cache */
    private static final String CONTENT_PREFIX = "content";

    /** Prefix cho content metadata cache */
    private static final String METADATA_PREFIX = "metadata";

    /** Prefix cho user profile cache */
    private static final String USER_PREFIX = "user";

    /** Prefix cho feed page cache */
    private static final String FEED_PREFIX = "feed";

    /** Separator giữa các phần của key */
    private static final String SEP = ":";

    private CacheKeyBuilder() {
        // Utility class — không cho phép instantiate
    }

    /**
     * Cache key cho content detail.
     * Ví dụ: content:42
     *
     * @param contentId Content ID
     * @return Cache key string
     */
    public static String content(Long contentId) {
        return CONTENT_PREFIX + SEP + contentId;
    }

    /**
     * Cache key cho content metadata.
     * Ví dụ: metadata:42
     *
     * @param contentId Content ID
     * @return Cache key string
     */
    public static String metadata(Long contentId) {
        return METADATA_PREFIX + SEP + contentId;
    }

    /**
     * Cache key cho user profile.
     * Ví dụ: user:7:profile
     *
     * <p>Task 4.4 sẽ thêm version: user:7:v3:profile
     *
     * @param userId User ID
     * @return Cache key string
     */
    public static String userProfile(Long userId) {
        return USER_PREFIX + SEP + userId + SEP + "profile";
    }

    /**
     * Versioned cache key cho user profile.
     * Ví dụ: user:7:v3:profile
     *
     * <p>Mỗi version = unique key → concurrent writes KHÔNG conflict.
     * Orphaned keys (version cũ) tự expire theo TTL.
     *
     * @param userId  User ID
     * @param version Version number từ DB column users.version
     * @return Versioned cache key string
     */
    public static String versionedUserProfile(Long userId, Integer version) {
        return USER_PREFIX + SEP + userId + SEP + "v" + version + SEP + "profile";
    }

    /**
     * Cache key cho feed page (cursor-based).
     * Ví dụ: feed:page:2024-01-15T10:30:00Z hoặc feed:page:first
     *
     * <p>cursor = null → "first" (trang đầu).
     *
     * @param cursor Cursor string (createdAt ISO format) hoặc null
     * @return Cache key string
     */
    public static String feedPage(String cursor) {
        String cursorPart = (cursor == null || cursor.isBlank()) ? "first" : cursor;
        return FEED_PREFIX + SEP + "page" + SEP + cursorPart;
    }

    /**
     * Pattern cho tất cả feed page cache keys.
     * Dùng cho cascade invalidation khi content mới được tạo.
     * Ví dụ: feed:*
     *
     * <p>⚠️ Dùng với CacheService.deleteByPattern() — SCAN based, safe cho production.
     *
     * @return Glob pattern string
     */
    public static String feedPattern() {
        return FEED_PREFIX + SEP + "*";
    }
}
