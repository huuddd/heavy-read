package com.example.platform.config.datasource;

/**
 * DataSourceType — Enum định nghĩa loại datasource trong hệ thống.
 *
 * <p>Dùng làm routing key cho AbstractRoutingDataSource:
 * <ul>
 *   <li>LEADER: PostgreSQL primary (R/W) — nhận tất cả write operations</li>
 *   <li>FOLLOWER: PostgreSQL standby (R/O) — nhận read operations</li>
 * </ul>
 *
 * <p>Design: Enum thay vì String constant — type-safe, compiler kiểm tra lỗi chính tả.
 */
public enum DataSourceType {

    /**
     * Primary datasource — PostgreSQL leader (R/W).
     * Dùng cho: INSERT, UPDATE, DELETE, và read-after-write scenarios.
     */
    LEADER,

    /**
     * Replica datasource — PostgreSQL follower (R/O).
     * Dùng cho: SELECT queries qua @Transactional(readOnly = true).
     * Eventual consistency: data có thể chậm vài ms so với leader (replication lag).
     */
    FOLLOWER
}
