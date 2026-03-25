package com.example.platform.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * KeyFanoutCache — Nhân bản hot key thành N shards để giảm tải Redis single-key contention.
 *
 * <p>Vấn đề giải quyết: Redis single-threaded → 1 hot key nhận 100k ops/s
 * → CPU core bão hòa, các key khác bị head-of-line blocking.
 * Trong Redis Cluster: 1 key = 1 slot = 1 node → node đó overload.
 *
 * <p>Giải pháp: nhân bản key thành N shards:
 * <pre>
 *   content:42 → content:42:shard:0, content:42:shard:1, ..., content:42:shard:7
 *
 *   READ:  hash(threadId) % N → chọn 1 shard → 1 GET
 *   WRITE: SET tất cả N shards → N SET commands
 *   DELETE: DEL tất cả N shards → N DEL commands
 * </pre>
 *
 * <p>Kết hợp với HotKeyCoalescer (task 4.1):
 * <ul>
 *   <li>Coalescing → bảo vệ DB (1 query thay vì 1000)</li>
 *   <li>Fanout → bảo vệ Redis (load phân tán N shards)</li>
 *   <li>Defense in depth: 2 layers cùng bảo vệ</li>
 * </ul>
 *
 * <p>Scalability: N = 8 mặc định → 100k ops/s ÷ 8 = 12.5k ops/shard.
 * Redis Cluster: 8 shards có thể nằm trên 8 nodes → linear scale.
 *
 * <p>Design pattern: Decorator — wrap CacheService, thêm fanout logic.
 * Caller dùng KeyFanoutCache thay vì CacheService cho hot keys.
 * SOLID — Open/Closed: thêm fanout mà không sửa CacheService.
 */
@Component
public class KeyFanoutCache {

    private static final Logger log = LoggerFactory.getLogger(KeyFanoutCache.class);

    /** Separator giữa base key và shard index */
    private static final String SHARD_SEP = ":shard:";

    /** Số lượng shards mặc định — power of 2 cho modulo hiệu quả */
    private static final int DEFAULT_SHARD_COUNT = 8;

    private final CacheService cacheService;
    private final int shardCount;

    public KeyFanoutCache(CacheService cacheService) {
        this.cacheService = cacheService;
        this.shardCount = DEFAULT_SHARD_COUNT;
    }

    /**
     * Đọc data từ 1 shard (hash-based selection).
     *
     * <p>Shard selection: hash(threadId) % N → deterministic, consistent.
     * Cùng thread → cùng shard → predictable cache behavior.
     *
     * @param baseKey Cache key gốc (ví dụ "content:42")
     * @param type    Target class
     * @param <T>     Return type
     * @return Cached value hoặc null nếu miss
     */
    public <T> T get(String baseKey, Class<T> type) {
        int shard = selectShard();
        String shardKey = buildShardKey(baseKey, shard);
        return cacheService.get(shardKey, type);
    }

    /**
     * Ghi data vào TẤT CẢ N shards.
     *
     * <p>Write amplification: 1 logical write → N physical writes.
     * Chấp nhận được vì:
     * <ul>
     *   <li>Write frequency thấp (chỉ khi cache miss)</li>
     *   <li>N = 8 → 8 SET commands = ~0.5ms total</li>
     *   <li>Đảm bảo mọi shard có data → bất kỳ thread nào GET đều HIT</li>
     * </ul>
     *
     * @param baseKey  Cache key gốc
     * @param value    Object cần cache
     * @param ttl      Time-to-live
     * @param timeUnit Time unit
     */
    public void set(String baseKey, Object value, long ttl, TimeUnit timeUnit) {
        // Ghi tất cả shards — đảm bảo mọi thread GET đều HIT
        for (int i = 0; i < shardCount; i++) {
            String shardKey = buildShardKey(baseKey, i);
            cacheService.set(shardKey, value, ttl, timeUnit);
        }
        log.debug("Fanout SET: {} → {} shards", baseKey, shardCount);
    }

    /**
     * Xóa TẤT CẢ N shards — dùng cho invalidation.
     *
     * <p>PHẢI xóa tất cả shards — nếu chỉ xóa 1 shard,
     * các threads hash tới shard khác vẫn đọc stale data.
     *
     * @param baseKey Cache key gốc
     */
    public void delete(String baseKey) {
        int deleted = 0;
        for (int i = 0; i < shardCount; i++) {
            String shardKey = buildShardKey(baseKey, i);
            if (cacheService.delete(shardKey)) {
                deleted++;
            }
        }
        log.debug("Fanout DELETE: {} → {}/{} shards removed", baseKey, deleted, shardCount);
    }

    /**
     * Chọn shard index dựa trên thread ID.
     *
     * <p>hash(threadId) % N — deterministic, zero overhead.
     * Math.abs() để tránh negative modulo.
     *
     * @return Shard index [0, shardCount)
     */
    private int selectShard() {
        long threadId = Thread.currentThread().threadId();
        return (int) (Math.abs(threadId) % shardCount);
    }

    /**
     * Build shard key từ base key + shard index.
     * Ví dụ: "content:42" + shard 3 → "content:42:shard:3"
     */
    private String buildShardKey(String baseKey, int shardIndex) {
        return baseKey + SHARD_SEP + shardIndex;
    }

    /**
     * Số shards hiện tại — dùng cho monitoring/debugging.
     */
    public int getShardCount() {
        return shardCount;
    }
}
