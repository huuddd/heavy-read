package com.example.platform.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * HotKeyCoalescer — Deduplicate concurrent requests for the same cache key.
 *
 * <p>Vấn đề giải quyết: khi 1 cache key nhận hàng nghìn request/giây đồng thời
 * (hot key problem), nếu tất cả đều miss và query DB thì DB sẽ bị overload.
 *
 * <p>Giải pháp: chỉ 1 request đầu tiên được phép query DB, các request còn lại
 * chờ CompletableFuture của request đó hoàn thành.
 *
 * <p>Cơ chế:
 * <pre>
 *   ConcurrentHashMap&lt;String, CompletableFuture&lt;Object&gt;&gt; inFlight
 *
 *   Request arrives:
 *     1. putIfAbsent(key, newFuture)
 *        → return null    → mình WIN → query DB → future.complete(result) → remove key
 *        → return existing → mình LOSE → chờ existing.get(timeout)
 * </pre>
 *
 * <p>Scalability: hiệu quả trong 1 JVM instance. Nếu có nhiều instances,
 * cần Redis-level coalescing hoặc kết hợp với key fanout (task 4.2).
 *
 * <p>Design pattern: Lock-free concurrency (CAS via ConcurrentHashMap).
 * SOLID — Single Responsibility: class này CHỈ dedup, không biết cache hay DB.
 *
 * @see ConcurrentHashMap#putIfAbsent — atomic, lock-free (CAS internally)
 * @see CompletableFuture — non-blocking result sharing between threads
 */
@Component
public class HotKeyCoalescer {

    private static final Logger log = LoggerFactory.getLogger(HotKeyCoalescer.class);

    /**
     * Default timeout cho waiting threads — 5 giây.
     * Nếu DB query thường < 100ms, 5s là rất generous.
     * Quá ngắn → false timeout khi DB chậm.
     * Quá dài → threads block lâu nếu DB thực sự bị treo.
     */
    private static final long DEFAULT_TIMEOUT_SECONDS = 5;

    /**
     * Map chứa các in-flight requests.
     * Key: cache key (ví dụ "content:42")
     * Value: CompletableFuture đang chờ DB query hoàn thành
     *
     * <p>Lifecycle: key tồn tại trong map CHỈ trong thời gian DB query chạy.
     * Sau khi complete → remove ngay → không chiếm memory lâu dài.
     */
    private final ConcurrentHashMap<String, CompletableFuture<Object>> inFlight =
            new ConcurrentHashMap<>();

    /**
     * Coalesce concurrent requests cho cùng 1 key.
     *
     * <p>Chỉ 1 thread (winner) thực sự gọi supplier (DB query).
     * Các threads khác (losers) chờ kết quả từ CompletableFuture.
     *
     * <p>Flow:
     * <ol>
     *   <li>Tạo new CompletableFuture</li>
     *   <li>putIfAbsent(key, future) — atomic race</li>
     *   <li>WIN (return null): execute supplier → complete future → remove key</li>
     *   <li>LOSE (return existing): wait existing future with timeout</li>
     * </ol>
     *
     * @param key      Cache key (từ CacheKeyBuilder)
     * @param supplier Hàm thực thi DB query — CHỈ gọi bởi winner thread
     * @param <T>      Return type
     * @return Kết quả từ supplier (winner) hoặc từ shared future (losers)
     */
    public <T> T coalesce(String key, Supplier<T> supplier) {
        CompletableFuture<Object> newFuture = new CompletableFuture<>();

        // Atomic race: chỉ 1 thread WIN (putIfAbsent return null)
        CompletableFuture<Object> existingFuture = inFlight.putIfAbsent(key, newFuture);

        if (existingFuture != null) {
            // LOSE — có thread khác đang query DB cho key này
            // Chờ kết quả từ future của winner thread
            return waitForResult(key, existingFuture);
        }

        // WIN — mình là thread đầu tiên, thực hiện DB query
        try {
            log.debug("Coalescer WIN for key '{}' — executing DB query", key);
            T result = supplier.get();
            newFuture.complete(result);
            return result;
        } catch (Exception e) {
            // DB query fail → complete exceptionally → losers nhận exception
            newFuture.completeExceptionally(e);
            throw e;
        } finally {
            // LUÔN remove key — tránh memory leak
            // Sau remove, request tiếp theo sẽ tạo future mới → query DB mới
            inFlight.remove(key);
        }
    }

    /**
     * Chờ kết quả từ future của winner thread (loser path).
     *
     * <p>Timeout protection: nếu winner thread bị treo (DB timeout, deadlock),
     * loser không chờ forever. Sau timeout → fallback: throw exception
     * → caller có thể retry hoặc query DB trực tiếp.
     *
     * @param key    Cache key (cho logging)
     * @param future CompletableFuture từ winner thread
     * @param <T>    Return type
     * @return Kết quả từ winner thread
     */
    @SuppressWarnings("unchecked")
    private <T> T waitForResult(String key, CompletableFuture<Object> future) {
        try {
            log.debug("Coalescer WAIT for key '{}' — another thread is querying", key);
            Object result = future.get(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return (T) result;
        } catch (TimeoutException e) {
            log.warn("Coalescer TIMEOUT for key '{}' after {}s — winner thread may be stuck",
                    key, DEFAULT_TIMEOUT_SECONDS);
            throw new RuntimeException("Coalescer timeout waiting for key: " + key, e);
        } catch (Exception e) {
            // Winner thread threw exception → propagate to losers
            log.warn("Coalescer EXCEPTION for key '{}': {}", key, e.getMessage());
            if (e.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new RuntimeException("Coalescer failed for key: " + key, e);
        }
    }

    /**
     * Số lượng in-flight requests hiện tại — dùng cho monitoring/debugging.
     *
     * @return Số keys đang có pending future
     */
    public int getInFlightCount() {
        return inFlight.size();
    }
}
