package com.example.platform;

/**
 * ContentPlatformApplication — Entry point cho Read-Heavy Content Delivery Platform.
 *
 * <p>Đây là Spring Boot application phục vụ nền tảng phân phối nội dung số
 * với kiến trúc tối ưu cho read-heavy workload (read:write ratio ≥ 50:1).
 *
 * <p>Kiến trúc tổng quan:
 * <ul>
 *   <li>PostgreSQL Leader (R/W) + Follower (R/O) — streaming replication</li>
 *   <li>Redis — application-level cache (L2)</li>
 *   <li>Caffeine — local in-process cache (L1) [task 4.2]</li>
 *   <li>CDN — edge cache layer [task 5.1]</li>
 * </ul>
 *
 * <p>Design pattern: Package-by-Feature
 * <br>Mỗi domain (content, user, feed, cache, cdn) là 1 package riêng biệt,
 * đảm bảo high cohesion và low coupling giữa các module.
 *
 * @see <a href="docs/plan.md">Implementation Plan</a>
 */
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(exclude = {DataSourceAutoConfiguration.class})
@EnableScheduling
public class ContentPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(ContentPlatformApplication.class, args);
    }
}
