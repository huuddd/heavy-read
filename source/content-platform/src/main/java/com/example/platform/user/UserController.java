package com.example.platform.user;

import com.example.platform.cache.CachedResult;
import com.example.platform.cdn.CacheControlService;
import com.example.platform.user.dto.UpdateProfileRequest;
import com.example.platform.user.dto.UserProfileResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * UserController — REST controller cho user profile endpoints.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>GET /api/v1/users/{id}/profile — đọc profile (versioned cache-aside, task 4.4)</li>
 *   <li>PUT /api/v1/users/{id}/profile — update profile (trigger version bump + proactive cache)</li>
 * </ul>
 *
 * <p>Design: Thin Controller — business logic ở UserService.
 * X-Cache header dynamic từ CachedResult (HIT/MISS).
 * Cache-Control: private (task 5.1) — user-specific data, chỉ browser cache.
 */
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;
    private final CacheControlService cacheControlService;

    public UserController(UserService userService,
                          CacheControlService cacheControlService) {
        this.userService = userService;
        this.cacheControlService = cacheControlService;
    }

    /**
     * GET /api/v1/users/{id}/profile — Đọc user profile.
     *
     * <p>Cache strategy: Versioned cache-aside, TTL 3 phút.
     * Cache versioning (task 4.4): key = user:{id}:v{version}:profile
     *
     * <p>Response headers:
     * <ul>
     *   <li>X-Cache: HIT (từ Redis) | MISS (từ DB, đã cache)</li>
     *   <li>Cache-Control: private, max-age=60, stale-while-revalidate=120</li>
     *   <li>ETag: "user-{id}-v{version}" — cho conditional GET</li>
     * </ul>
     */
    @GetMapping("/{id}/profile")
    public ResponseEntity<UserProfileResponse> getProfile(@PathVariable Long id) {
        CachedResult<UserProfileResponse> result = userService.getProfile(id);
        return ResponseEntity.ok()
                .header("X-Cache", result.status().name())
                .header(HttpHeaders.CACHE_CONTROL, cacheControlService.userProfile())
                .header(HttpHeaders.ETAG, "\"user-" + id + "-v" + result.data().version() + "\"")
                .body(result.data());
    }

    /**
     * PUT /api/v1/users/{id}/profile — Update user profile.
     *
     * <p>Write operation → leader DB (task 2.3).
     * DB trigger tự bump version nếu data thực sự thay đổi.
     * Cache versioning (task 4.4): proactive populate new versioned key.
     * Cache-Control: no-store — write operations KHÔNG cache.
     */
    @PutMapping("/{id}/profile")
    public ResponseEntity<UserProfileResponse> updateProfile(
            @PathVariable Long id,
            @Valid @RequestBody UpdateProfileRequest request) {
        UserProfileResponse profile = userService.updateProfile(id, request);
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, cacheControlService.noStore())
                .body(profile);
    }
}
