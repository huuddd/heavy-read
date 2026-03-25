package com.example.platform.cache;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * CacheTtlProperties — Type-safe binding cho TTL config từ application.yml.
 *
 * <p>Bind từ prefix "app.cache.ttl":
 * <pre>
 *   app:
 *     cache:
 *       ttl:
 *         content-detail-minutes: 10
 *         user-profile-minutes: 3
 *         feed-seconds: 45
 *         metadata-minutes: 30
 * </pre>
 *
 * <p>Tại sao @ConfigurationProperties thay vì @Value:
 * <ul>
 *   <li>Type-safe: compiler kiểm tra field type</li>
 *   <li>Grouped: tất cả TTL config trong 1 class → dễ review</li>
 *   <li>IDE autocomplete khi edit application.yml</li>
 *   <li>Override qua env var: APP_CACHE_TTL_CONTENT_DETAIL_MINUTES=20</li>
 * </ul>
 *
 * <p>Tại sao @Component thay vì @EnableConfigurationProperties:
 * Component scanning tự detect → không cần thêm annotation ở main class.
 *
 * <p>Design: Externalized Configuration pattern (12-Factor App).
 * Thay đổi TTL chỉ cần sửa yml + restart — không cần rebuild code.
 */
@Component
@ConfigurationProperties(prefix = "app.cache.ttl")
public class CacheTtlProperties {

    /** TTL cho content detail — default 10 phút. Content đã publish hiếm khi edit. */
    private long contentDetailMinutes = 10;

    /** TTL cho user profile — default 3 phút. User đổi avatar/bio thỉnh thoảng. */
    private long userProfileMinutes = 3;

    /** TTL cho feed — default 45 giây. Content mới liên tục, user expect fresh. */
    private long feedSeconds = 45;

    /** TTL cho metadata — default 30 phút. Tags, category gần như không đổi. */
    private long metadataMinutes = 30;

    // -- Getters & Setters (cần cho @ConfigurationProperties binding) --

    public long getContentDetailMinutes() {
        return contentDetailMinutes;
    }

    public void setContentDetailMinutes(long contentDetailMinutes) {
        this.contentDetailMinutes = contentDetailMinutes;
    }

    public long getUserProfileMinutes() {
        return userProfileMinutes;
    }

    public void setUserProfileMinutes(long userProfileMinutes) {
        this.userProfileMinutes = userProfileMinutes;
    }

    public long getFeedSeconds() {
        return feedSeconds;
    }

    public void setFeedSeconds(long feedSeconds) {
        this.feedSeconds = feedSeconds;
    }

    public long getMetadataMinutes() {
        return metadataMinutes;
    }

    public void setMetadataMinutes(long metadataMinutes) {
        this.metadataMinutes = metadataMinutes;
    }
}
