package com.example.platform.config.datasource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * DataSourceContextHolder — ThreadLocal wrapper quản lý routing key cho mỗi thread.
 *
 * <p>Mỗi HTTP request chạy trên 1 thread (Tomcat thread pool).
 * ThreadLocal đảm bảo routing key tách biệt giữa các request song song.
 *
 * <p>Lifecycle:
 * <ol>
 *   <li>TransactionRoutingAspect set key TRƯỚC khi transaction bắt đầu</li>
 *   <li>RoutingDataSource đọc key khi cần lấy connection</li>
 *   <li>TransactionRoutingAspect clear key SAU khi transaction kết thúc</li>
 * </ol>
 *
 * <p>⚠️ QUAN TRỌNG: PHẢI gọi clear() sau mỗi request.
 * Tomcat reuse threads từ pool — nếu không clear, routing key cũ
 * sẽ leak sang request tiếp theo trên cùng thread → query đi sai DB.
 *
 * <p>Design pattern: Thread-local Storage pattern.
 * Alternative: request-scoped bean — nhưng ThreadLocal đơn giản hơn
 * và không cần Spring context.
 */
public final class DataSourceContextHolder {

    private static final Logger log = LoggerFactory.getLogger(DataSourceContextHolder.class);

    // ThreadLocal giữ routing key cho thread hiện tại
    // Default: null → RoutingDataSource sẽ fallback sang LEADER
    private static final ThreadLocal<DataSourceType> CONTEXT = new ThreadLocal<>();

    private DataSourceContextHolder() {
        // Utility class — không cho phép instantiate
    }

    /**
     * Set routing key cho thread hiện tại.
     * Gọi bởi TransactionRoutingAspect TRƯỚC khi transaction bắt đầu.
     *
     * @param dataSourceType LEADER hoặc FOLLOWER
     */
    public static void set(DataSourceType dataSourceType) {
        log.debug("Routing datasource set to: {}", dataSourceType);
        CONTEXT.set(dataSourceType);
    }

    /**
     * Lấy routing key của thread hiện tại.
     * Gọi bởi RoutingDataSource.determineCurrentLookupKey().
     *
     * @return DataSourceType hiện tại, hoặc null nếu chưa set
     */
    public static DataSourceType get() {
        return CONTEXT.get();
    }

    /**
     * Clear routing key — PHẢI gọi sau mỗi transaction.
     * Tránh ThreadLocal leak khi Tomcat reuse thread.
     */
    public static void clear() {
        log.debug("Routing datasource context cleared");
        CONTEXT.remove();
    }
}
