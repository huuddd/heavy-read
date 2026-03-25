package com.example.platform.config.datasource;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;

/**
 * RoutingDataSource — Runtime datasource router dựa trên transaction context.
 *
 * <p>Extends AbstractRoutingDataSource (Spring built-in) — override duy nhất
 * method determineCurrentLookupKey() để trả routing key từ ThreadLocal.
 *
 * <p>Cách hoạt động:
 * <ol>
 *   <li>DataSourceConfig register 2 target datasources: LEADER, FOLLOWER</li>
 *   <li>Khi cần connection, Spring gọi determineCurrentLookupKey()</li>
 *   <li>Method trả về LEADER hoặc FOLLOWER từ DataSourceContextHolder</li>
 *   <li>AbstractRoutingDataSource lookup datasource tương ứng</li>
 *   <li>Trả connection từ đúng pool (pg-leader hoặc pg-follower)</li>
 * </ol>
 *
 * <p>Fallback: nếu ThreadLocal chưa set (null) → dùng default datasource = LEADER.
 * Đảm bảo write operation luôn đi leader ngay cả khi AOP miss.
 *
 * <p>Design: Single Responsibility — class này CHỈ route, không config.
 * Config nằm ở DataSourceConfig.
 */
public class RoutingDataSource extends AbstractRoutingDataSource {

    /**
     * Trả routing key cho request hiện tại.
     *
     * <p>Gọi bởi AbstractRoutingDataSource mỗi khi cần lấy connection.
     * Key mapping: LEADER → leader HikariDataSource, FOLLOWER → follower HikariDataSource.
     *
     * @return DataSourceType.LEADER hoặc DataSourceType.FOLLOWER
     */
    @Override
    protected Object determineCurrentLookupKey() {
        DataSourceType current = DataSourceContextHolder.get();
        // Fallback: nếu chưa set → LEADER (safe default cho write)
        return current != null ? current : DataSourceType.LEADER;
    }
}
