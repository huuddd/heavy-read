package com.example.platform.cdn;

import org.springframework.http.CacheControl;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * CacheControlService -- Build Cache-Control header per content type.
 *
 * &lt;p&gt;Moi loai data co freshness requirement khac nhau:
 * &lt;ul&gt;
 *   &lt;li&gt;Content detail: on dinh -- CDN cache 10 phut, browser 5 phut&lt;/li&gt;
 *   &lt;li&gt;Metadata: rat on dinh -- cache 30 phut&lt;/li&gt;
 *   &lt;li&gt;User profile: user-specific -- private, chi browser, 1 phut&lt;/li&gt;
 *   &lt;li&gt;Feed: thay doi nhanh -- cache ngan 30s&lt;/li&gt;
 * &lt;/ul&gt;
 *
 * &lt;p&gt;Key directives:
 * &lt;ul&gt;
 *   &lt;li&gt;public: CDN/proxy DUOC PHEP cache&lt;/li&gt;
 *   &lt;li&gt;private: CHI browser cache, CDN KHONG duoc&lt;/li&gt;
 *   &lt;li&gt;max-age: browser cache duration&lt;/li&gt;
 *   &lt;li&gt;s-maxage: shared cache (CDN) duration -- override max-age cho CDN&lt;/li&gt;
 *   &lt;li&gt;stale-while-revalidate: CDN tra stale data while async revalidating&lt;/li&gt;
 *   &lt;li&gt;stale-if-error: CDN tra stale data neu origin down&lt;/li&gt;
 * &lt;/ul&gt;
 *
 * &lt;p&gt;stale-while-revalidate tuong tu StampedeGuard (task 4.3) o CDN layer:
 * CDN tra data cu ngay (zero latency) -- async refresh o background.
 *
 * &lt;p&gt;SOLID -- Single Responsibility: class nay CHI build Cache-Control headers.
 * Strategy pattern: moi content type co strategy rieng.
 */
@Service
public class CacheControlService {

    /**
     * Cache-Control cho content detail.
     * Content da publish on dinh -- CDN cache lau hon browser:
     * public, max-age=300, s-maxage=600, stale-while-revalidate=3600, stale-if-error=86400
     */
    public String contentDetail() {
        return CacheControl.maxAge(Duration.ofMinutes(5))
                .cachePublic()
                .sMaxAge(Duration.ofMinutes(10))
                .staleWhileRevalidate(Duration.ofHours(1))
                .staleIfError(Duration.ofHours(24))
                .getHeaderValue();
    }

    /**
     * Cache-Control cho content metadata.
     * Metadata (tags, category, word count) rat on dinh:
     * public, max-age=1800, s-maxage=3600, stale-while-revalidate=3600
     */
    public String contentMetadata() {
        return CacheControl.maxAge(Duration.ofMinutes(30))
                .cachePublic()
                .sMaxAge(Duration.ofHours(1))
                .staleWhileRevalidate(Duration.ofHours(1))
                .getHeaderValue();
    }

    /**
     * Cache-Control cho user profile.
     * User-specific data -- private (CHI browser, CDN KHONG cache):
     * private, max-age=60, stale-while-revalidate=120
     */
    public String userProfile() {
        return CacheControl.maxAge(Duration.ofMinutes(1))
                .cachePrivate()
                .staleWhileRevalidate(Duration.ofMinutes(2))
                .getHeaderValue();
    }

    /**
     * Cache-Control cho feed.
     * Feed thay doi nhanh -- cache ngan:
     * public, max-age=30, s-maxage=45, stale-while-revalidate=60
     */
    public String feed() {
        return CacheControl.maxAge(Duration.ofSeconds(30))
                .cachePublic()
                .sMaxAge(Duration.ofSeconds(45))
                .staleWhileRevalidate(Duration.ofMinutes(1))
                .getHeaderValue();
    }

    /**
     * Cache-Control cho write operations (POST/PUT/DELETE).
     * Write operations KHONG BAO GIO cache.
     */
    public String noStore() {
        return CacheControl.noStore().getHeaderValue();
    }
}
