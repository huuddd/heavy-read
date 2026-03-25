package com.example.platform.cdn;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;

/**
 * SignedUrlService — HMAC-SHA256 signed URL generation và validation.
 *
 * <p>Vấn đề giải quyết: content access-controlled hoặc CDN-served cần URL
 * có thời hạn, không thể bị forge hoặc reuse sau khi hết hạn.
 *
 * <p>Cơ chế:
 * <pre>
 *   Sign:   signature = HMAC-SHA256(secretKey, "{contentId}:{expiresTimestamp}")
 *   URL:    /api/v1/content/{id}?expires={timestamp}&amp;sig={hex_signature}
 *   Verify: recompute HMAC → compare với sig param → check expires > now
 * </pre>
 *
 * <p>Tại sao HMAC-SHA256 thay vì JWT:
 * <ul>
 *   <li>Simple: chỉ cần secret + SHA256 → compact signature (~64 hex chars)</li>
 *   <li>Fast: ~0.01ms verify — no JSON parsing, no base64 decode</li>
 *   <li>Compact URL: short signature vs JWT 200+ chars</li>
 * </ul>
 *
 * <p>Security: secret key từ environment variable (CDN_SIGNED_URL_SECRET).
 * KHÔNG hardcode trong code. Default value chỉ cho dev environment.
 *
 * <p>Thread safety: javax.crypto.Mac KHÔNG thread-safe → tạo mới mỗi lần verify/sign.
 *
 * <p>Design: Stateless verification — không cần DB lookup, chỉ cần secret key.
 * SOLID — Single Responsibility: class này CHỈ sign/verify URL.
 */
@Service
public class SignedUrlService {

    private static final Logger log = LoggerFactory.getLogger(SignedUrlService.class);
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String SEPARATOR = ":";

    private final String secretKey;
    private final long expirySeconds;

    public SignedUrlService(
            @Value("${app.cdn.signed-url.secret-key}") String secretKey,
            @Value("${app.cdn.signed-url.expiry-seconds:3600}") long expirySeconds) {
        this.secretKey = secretKey;
        this.expirySeconds = expirySeconds;
    }

    /**
     * Tạo signed URL cho content.
     *
     * <p>URL format: /api/v1/content/{id}?expires={timestamp}&amp;sig={hex}
     *
     * @param contentId Content ID
     * @return SignedUrlResult chứa full URL và expiry time
     */
    public SignedUrlResult generateSignedUrl(Long contentId) {
        long expiresAt = Instant.now().getEpochSecond() + expirySeconds;
        String signature = computeSignature(contentId, expiresAt);
        String signedUrl = String.format("/api/v1/content/%d?expires=%d&sig=%s",
                contentId, expiresAt, signature);

        log.debug("Generated signed URL for content:{}, expires={}", contentId, expiresAt);
        return new SignedUrlResult(signedUrl, Instant.ofEpochSecond(expiresAt));
    }

    /**
     * Verify signed URL parameters.
     *
     * <p>Check 2 điều kiện:
     * <ol>
     *   <li>URL chưa hết hạn: expires > current time</li>
     *   <li>Signature hợp lệ: recompute HMAC == sig param</li>
     * </ol>
     *
     * <p>Constant-time comparison để tránh timing attack.
     *
     * @param contentId Content ID từ path
     * @param expires   Expiry timestamp từ query param
     * @param signature Signature hex từ query param
     * @return true nếu URL hợp lệ và chưa hết hạn
     */
    public boolean verifySignature(Long contentId, long expires, String signature) {
        // 1. Check expiry
        if (Instant.now().getEpochSecond() > expires) {
            log.debug("Signed URL expired for content:{}, expires={}", contentId, expires);
            return false;
        }

        // 2. Recompute và compare (constant-time)
        String expected = computeSignature(contentId, expires);
        boolean valid = constantTimeEquals(expected, signature);

        if (!valid) {
            log.warn("Invalid signature for content:{}", contentId);
        }

        return valid;
    }

    /**
     * Compute HMAC-SHA256 signature.
     *
     * <p>Message format: "{contentId}:{expires}"
     * → deterministic, compact, không thể bị tách rời (separator = ":")
     *
     * <p>Tạo Mac instance mới mỗi lần → thread-safe (Mac is NOT thread-safe).
     *
     * @param contentId Content ID
     * @param expires   Expiry timestamp (epoch seconds)
     * @return Hex-encoded signature string
     */
    private String computeSignature(Long contentId, long expires) {
        try {
            String message = contentId + SEPARATOR + expires;
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec keySpec = new SecretKeySpec(
                    secretKey.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
            mac.init(keySpec);
            byte[] hmacBytes = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hmacBytes);
        } catch (Exception e) {
            throw new RuntimeException("Failed to compute HMAC signature", e);
        }
    }

    /**
     * Constant-time string comparison — tránh timing attack.
     *
     * <p>Timing attack: attacker measure thời gian compare → suy ra signature từng byte.
     * Constant-time: luôn compare TẤT CẢ bytes bất kể match hay không.
     */
    private boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) {
            return false;
        }
        int result = 0;
        for (int i = 0; i < a.length(); i++) {
            result |= a.charAt(i) ^ b.charAt(i);
        }
        return result == 0;
    }

    /**
     * DTO cho signed URL result.
     *
     * @param signedUrl Full signed URL path with query params
     * @param expiresAt Expiry instant
     */
    public record SignedUrlResult(String signedUrl, Instant expiresAt) {
    }
}
