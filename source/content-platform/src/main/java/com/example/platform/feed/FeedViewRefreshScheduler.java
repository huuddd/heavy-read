package com.example.platform.feed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * FeedViewRefreshScheduler — Scheduled job để refresh materialized view feed_view.
 *
 * <p>Materialized view là snapshot tĩnh — cần REFRESH để cập nhật data mới.
 * Job này chạy định kỳ (configurable interval) để refresh MV.
 *
 * <p>Tại sao dùng Spring @Scheduled thay vì pg_cron:
 * <ul>
 *   <li>Không cần cài extension pg_cron trên PostgreSQL container</li>
 *   <li>Configurable qua application.yml — thay đổi interval không cần restart DB</li>
 *   <li>Logging tích hợp với Spring Boot (SLF4J)</li>
 *   <li>Có thể disable bằng config khi chạy test</li>
 * </ul>
 *
 * <p>REFRESH CONCURRENTLY: không lock SELECT trong khi refresh.
 * Readers vẫn thấy data cũ cho đến khi refresh hoàn tất → atomic swap.
 *
 * <p>Trade-off: data stale tối đa = refresh interval (default 30s).
 * Với feed endpoint, 30s staleness acceptable (đề bài cho phép eventual consistency).
 */
@Component
public class FeedViewRefreshScheduler {

    private static final Logger log = LoggerFactory.getLogger(FeedViewRefreshScheduler.class);

    private final JdbcTemplate jdbcTemplate;

    public FeedViewRefreshScheduler(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Refresh feed_view materialized view định kỳ.
     *
     * <p>CONCURRENTLY: không block concurrent SELECT queries.
     * Yêu cầu: MV phải có UNIQUE INDEX (idx_feed_view_content_id).
     *
     * <p>fixedRateString: interval giữa các lần refresh (milliseconds).
     * Default 30000ms (30s) — configurable qua app.feed.refresh-interval-ms.
     * initialDelay: chờ 60s sau startup để DB sẵn sàng.
     */
    @Scheduled(
            fixedRateString = "${app.feed.refresh-interval-ms:30000}",
            initialDelayString = "${app.feed.refresh-initial-delay-ms:60000}"
    )
    public void refreshFeedView() {
        long start = System.currentTimeMillis();
        try {
            jdbcTemplate.execute("REFRESH MATERIALIZED VIEW CONCURRENTLY feed_view");
            long elapsed = System.currentTimeMillis() - start;
            log.info("feed_view refreshed successfully in {}ms", elapsed);
        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - start;
            log.error("Failed to refresh feed_view after {}ms: {}", elapsed, e.getMessage());
            // Không throw — refresh failure không nên crash application
            // MV vẫn có data cũ → stale nhưng không down
        }
    }
}
