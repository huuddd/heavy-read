package com.example.platform.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * CacheService — Wrapper cho RedisTemplate, cung cấp get/set/delete với fault tolerance.
 *
 * <p>Trách nhiệm:
 * <ul>
 *   <li>GET: đọc cache, deserialize JSON → Java object</li>
 *   <li>SET: serialize Java object → JSON, lưu vào Redis với TTL</li>
 *   <li>DELETE: xóa cache key (dùng cho invalidation — task 3.3)</li>
 * </ul>
 *
 * <p>Design decisions:
 * <ul>
 *   <li><b>Fault tolerance</b>: mọi Redis operation wrap trong try-catch.
 *       Redis down → log.warn + return null/false → service fallback sang DB.
 *       Hệ thống degraded nhưng KHÔNG down.</li>
 *   <li><b>Jackson serialization</b>: JSON readable, cross-language compatible,
 *       debug dễ dàng qua redis-cli. KHÔNG dùng JDK serialization (binary, version-coupled).</li>
 *   <li><b>Generic get/set</b>: dùng ObjectMapper để deserialize JSON → bất kỳ type nào.
 *       Không hardcode type — reuse cho Content, User, Feed, etc.</li>
 * </ul>
 *
 * <p>SOLID — Single Responsibility: CacheService chỉ xử lý Redis I/O.
 * Cache key format → CacheKeyBuilder. TTL strategy → task 3.2 config.
 * Cache invalidation logic → task 3.3 trong Service layer.
 */
@Service
public class CacheService {

    private static final Logger log = LoggerFactory.getLogger(CacheService.class);

    private final RedisTemplate<String, Object> redisTemplate;
    private final ObjectMapper objectMapper;

    public CacheService(RedisTemplate<String, Object> redisTemplate,
                        ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * Đọc giá trị từ Redis cache.
     *
     * <p>Flow:
     * 1. Redis GET key → raw Object (đã deserialize bởi RedisConfig Jackson serializer)
     * 2. Convert raw Object → target type (vì Jackson có thể trả LinkedHashMap)
     * 3. Return typed object hoặc null nếu miss/error
     *
     * <p>Fault tolerance: Redis error → return null → caller fallback sang DB.
     *
     * @param key  Cache key (từ CacheKeyBuilder)
     * @param type Target class (ContentResponse.class, UserProfileResponse.class, ...)
     * @param <T>  Return type
     * @return Cached value hoặc null nếu miss/error
     */
    public <T> T get(String key, Class<T> type) {
        try {
            Object value = redisTemplate.opsForValue().get(key);
            if (value == null) {
                log.debug("Cache MISS: {}", key);
                return null;
            }
            // RedisTemplate với Jackson serializer có thể trả LinkedHashMap
            // thay vì typed object → dùng ObjectMapper.convertValue để convert an toàn
            T result = objectMapper.convertValue(value, type);
            log.debug("Cache HIT: {}", key);
            return result;
        } catch (Exception e) {
            // Redis down hoặc deserialization error → log + return null
            // Service sẽ fallback sang DB query — system degraded nhưng KHÔNG down
            log.warn("Cache GET failed for key '{}': {}", key, e.getMessage());
            return null;
        }
    }

    /**
     * Lưu giá trị vào Redis cache với TTL.
     *
     * <p>SET key value EX ttl — atomic operation.
     * Jackson serializer (đã config ở RedisConfig) tự serialize object → JSON.
     *
     * <p>Fault tolerance: Redis error → log.warn, KHÔNG throw.
     * Caller vẫn return data cho client — chỉ miss cơ hội cache.
     *
     * @param key      Cache key (từ CacheKeyBuilder)
     * @param value    Object cần cache (DTO record)
     * @param ttl      Time-to-live
     * @param timeUnit Time unit (SECONDS, MINUTES, ...)
     */
    public void set(String key, Object value, long ttl, TimeUnit timeUnit) {
        try {
            redisTemplate.opsForValue().set(key, value, ttl, timeUnit);
            log.debug("Cache SET: {} (TTL: {} {})", key, ttl, timeUnit);
        } catch (Exception e) {
            // Redis down → log + skip cache — data vẫn return từ DB
            log.warn("Cache SET failed for key '{}': {}", key, e.getMessage());
        }
    }

    /**
     * Xóa cache key — dùng cho cache invalidation (task 3.3).
     *
     * <p>Gọi khi data thay đổi (POST, PUT, DELETE) để xóa stale cache.
     *
     * @param key Cache key cần xóa
     * @return true nếu key tồn tại và đã xóa, false nếu key không tồn tại hoặc error
     */
    public boolean delete(String key) {
        try {
            Boolean deleted = redisTemplate.delete(key);
            log.debug("Cache DELETE: {} (existed: {})", key, deleted);
            return Boolean.TRUE.equals(deleted);
        } catch (Exception e) {
            log.warn("Cache DELETE failed for key '{}': {}", key, e.getMessage());
            return false;
        }
    }
}
