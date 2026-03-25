package com.example.platform.config.datasource;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.util.HashMap;
import java.util.Map;

/**
 * DataSourceConfig — Cấu hình dual datasource (leader + follower) + routing.
 *
 * <p>Tại sao cần config thủ công thay vì auto-config:
 * <ul>
 *   <li>Spring Boot auto-config chỉ tạo 1 datasource (spring.datasource.*)</li>
 *   <li>Ta cần 2 datasource riêng biệt: leader (R/W) + follower (R/O)</li>
 *   <li>RoutingDataSource wrap cả 2 → Spring JPA dùng RoutingDataSource làm primary</li>
 * </ul>
 *
 * <p>Bean hierarchy:
 * <pre>
 *   leaderDataSourceProperties → leaderDataSource (HikariCP pool)
 *   followerDataSourceProperties → followerDataSource (HikariCP pool)
 *         ↓                              ↓
 *   RoutingDataSource (primary bean) ← wraps both
 *         ↓
 *   Spring JPA EntityManagerFactory uses this
 * </pre>
 *
 * <p>Design: @ConfigurationProperties bind trực tiếp từ application.yml
 * → thay đổi config không cần sửa Java code.
 */
@Configuration
public class DataSourceConfig {

    // =========================================================================
    // Leader DataSource — Primary (R/W)
    // =========================================================================

    /**
     * Leader datasource properties — bind từ spring.datasource.*
     * (giữ nguyên key cũ để backward-compatible).
     */
    @Bean
    @ConfigurationProperties("spring.datasource")
    public DataSourceProperties leaderDataSourceProperties() {
        return new DataSourceProperties();
    }

    /**
     * Leader HikariCP datasource — connect tới pg-leader:5432.
     * Pool: max 20 connections, phù hợp cho write operations (ít hơn read).
     */
    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    public HikariDataSource leaderDataSource() {
        return leaderDataSourceProperties()
                .initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
    }

    // =========================================================================
    // Follower DataSource — Replica (R/O)
    // =========================================================================

    /**
     * Follower datasource properties — bind từ app.datasource.follower.*
     */
    @Bean
    @ConfigurationProperties("app.datasource.follower")
    public DataSourceProperties followerDataSourceProperties() {
        return new DataSourceProperties();
    }

    /**
     * Follower HikariCP datasource — connect tới pg-follower:5432.
     * Pool: max 30 connections (lớn hơn leader vì read-heavy, ratio ~60-70% traffic).
     */
    @Bean
    @ConfigurationProperties("app.datasource.follower.hikari")
    public HikariDataSource followerDataSource() {
        return followerDataSourceProperties()
                .initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
    }

    // =========================================================================
    // Routing DataSource — Wraps leader + follower
    // =========================================================================

    /**
     * Primary DataSource bean — RoutingDataSource.
     *
     * <p>Spring JPA EntityManagerFactory sẽ dùng bean này.
     * Mỗi khi cần connection, RoutingDataSource gọi determineCurrentLookupKey()
     * → trả LEADER hoặc FOLLOWER → lấy connection từ đúng pool.
     *
     * <p>Default target: LEADER — đảm bảo write luôn đi leader
     * ngay cả khi ThreadLocal chưa set.
     */
    @Bean
    @Primary
    public DataSource dataSource(
            @Qualifier("leaderDataSource") HikariDataSource leaderDataSource,
            @Qualifier("followerDataSource") HikariDataSource followerDataSource) {

        RoutingDataSource routingDataSource = new RoutingDataSource();

        // Map routing key → datasource
        Map<Object, Object> targetDataSources = new HashMap<>();
        targetDataSources.put(DataSourceType.LEADER, leaderDataSource);
        targetDataSources.put(DataSourceType.FOLLOWER, followerDataSource);
        routingDataSource.setTargetDataSources(targetDataSources);

        // Default = LEADER — safe fallback cho write operations
        routingDataSource.setDefaultTargetDataSource(leaderDataSource);

        return routingDataSource;
    }
}
