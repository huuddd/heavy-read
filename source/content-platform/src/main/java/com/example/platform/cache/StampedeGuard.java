package com.example.platform.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * StampedeGuard — Probabilistic Early Refresh để tránh cache stampede (thundering herd).
 *
 * <p>Vấn đề giải quyết: khi TTL expire, hàng nghìn request cùng miss → DB overload.
 * Dù có HotKeyCoalescer (task 4.1), vẫn có latency spike khi 9,999 threads block chờ.
 *
 * <p>Giải pháp: refresh cache TRƯỚC khi TTL hết. Trong "early refresh window"
 * (20% cuối TTL), mỗi request có xác suất nhỏ (10%) trigger async refresh.
 * <pre>
 *   TTL = 600s, earlyRefreshWindow = 120s (20% cuối)
 *
 *   T=0..479s:   HIT bình thường
 *   T=480..599s: early refresh window → random 10% trigger async refresh
 *   T=~490s:     1 request trigger → async DB query → SET cache (TTL reset)
 *                → cache KHÔNG BAO GIỜ expire → KHÔNG stampede!
 * </pre>
 *
 * <p>Tại sao async (non-blocking):
 * <ul>
 *   <li>Request trigger refresh VẪN trả stale data ngay (0.5ms)</li>
 *   <li>Background thread query DB + SET cache (1-10ms, không ai chờ)</li>
 *   <li>Zero latency impact cho user</li>
 * </ul>
 *
 * <p>Kết hợp với các layer khác:
 * <ul>
 *   <li>Layer 1: StampedeGuard → giảm 90%+ stampede events (refresh trước expire)</li>
 *   <li>Layer 2: HotKeyCoalescer → nếu vẫn miss → 1 DB query (task 4.1)</li>
 *   <li>Layer 3: KeyFanoutCache → load phân tán N shards (task 4.2)</li>
 * </ul>
 *
 * <p>Design pattern: Probabilistic Early Recomputation (PER).
 * SOLID — Single Responsibility: class này CHỈ quyết định "có nên refresh?" + trigger async.
 */
@Component
public class StampedeGuard {

    private static final Logger log = LoggerFactory.getLogger(StampedeGuard.class);

    /**
     * Early refresh window = 20% cuối TTL.
     * Ví dụ: TTL 600s → window = 120s cuối (từ 480s đến 600s).
     */
    private static final double EARLY_REFRESH_FACTOR = 0.2;

    /**
     * Xác suất trigger refresh khi trong early window.
     * 0.1 = 10% mỗi request → trung bình 1/10 requests trigger.
     * Với 1000 req/s → ~100 trigger/s trong window → thực tế chỉ 1 thắng (nhờ dedup).
     */
    private static final double REFRESH_PROBABILITY = 0.1;

    /**
     * Dedup map: đảm bảo chỉ 1 async refresh chạy tại 1 thời điểm per key.
     * Tránh 100 requests trong window → 100 async refresh → 100 DB queries.
     */
    private final ConcurrentHashMap<String, Boolean> refreshingKeys = new ConcurrentHashMap<>();

    private final RedisTemplate<String, Object> redisTemplate;

    public StampedeGuard(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Kiểm tra và trigger early refresh nếu cần.
     *
     * <p>Gọi khi cache HIT — kiểm tra remaining TTL:
     * <ol>
     *   <li>Lấy remaining TTL từ Redis</li>
     *   <li>Tính early refresh window = originalTtl * EARLY_REFRESH_FACTOR</li>
     *   <li>Nếu remainingTTL < window → random check probability</li>
     *   <li>Nếu should refresh → submit async task → return true</li>
     *   <li>Nếu không → return false (caller trả cached data bình thường)</li>
     * </ol>
     *
     * @param shardKey     Redis key thực tế (có thể là shard key từ fanout)
     * @param originalTtlSeconds TTL gốc (seconds) — dùng để tính early window
     * @param refreshTask  Async task thực hiện DB query + SET cache
     * @return true nếu đã trigger async refresh, false nếu không cần
     */
    public boolean checkAndRefresh(String shardKey, long originalTtlSeconds, Runnable refreshTask) {
        try {
            // Lấy remaining TTL từ Redis
            Long remainingTtl = redisTemplate.getExpire(shardKey, TimeUnit.SECONDS);

            // Key không tồn tại hoặc không có TTL → không cần early refresh
            if (remainingTtl == null || remainingTtl < 0) {
                return false;
            }

            // Tính early refresh window
            long earlyWindow = (long) (originalTtlSeconds * EARLY_REFRESH_FACTOR);

            // Chưa vào early refresh window → không cần refresh
            if (remainingTtl > earlyWindow) {
                return false;
            }

            // TRONG early refresh window → probabilistic check
            double random = ThreadLocalRandom.current().nextDouble();
            if (random >= REFRESH_PROBABILITY) {
                // Không trúng xác suất → để request khác refresh
                return false;
            }

            // Trúng xác suất → trigger async refresh (nếu chưa có refresh đang chạy)
            return triggerAsyncRefresh(shardKey, refreshTask);

        } catch (Exception e) {
            // Redis error → skip stampede guard, không ảnh hưởng normal flow
            log.warn("StampedeGuard check failed for '{}': {}", shardKey, e.getMessage());
            return false;
        }
    }

    /**
     * Trigger async refresh — dedup bằng ConcurrentHashMap.putIfAbsent().
     *
     * <p>Chỉ 1 async refresh per key tại 1 thời điểm:
     * <ul>
     *   <li>putIfAbsent return null → mình WIN → submit async task</li>
     *   <li>putIfAbsent return existing → ai đó đang refresh → skip</li>
     * </ul>
     *
     * @param key         Cache key (cho dedup)
     * @param refreshTask DB query + SET cache
     * @return true nếu đã trigger, false nếu có refresh đang chạy
     */
    private boolean triggerAsyncRefresh(String key, Runnable refreshTask) {
        // Dedup: chỉ 1 async refresh per key
        Boolean existing = refreshingKeys.putIfAbsent(key, Boolean.TRUE);
        if (existing != null) {
            log.debug("StampedeGuard: refresh already in progress for '{}'", key);
            return false;
        }

        log.info("StampedeGuard: triggering early refresh for '{}'", key);

        // Async refresh — non-blocking, request hiện tại trả stale data ngay
        CompletableFuture.runAsync(() -> {
            try {
                refreshTask.run();
                log.debug("StampedeGuard: early refresh completed for '{}'", key);
            } catch (Exception e) {
                log.warn("StampedeGuard: early refresh failed for '{}': {}", key, e.getMessage());
            } finally {
                // LUÔN remove — tránh blocking future refreshes
                refreshingKeys.remove(key);
            }
        });

        return true;
    }

    /**
     * Số keys đang refresh — dùng cho monitoring.
     */
    public int getRefreshingCount() {
        return refreshingKeys.size();
    }
}
