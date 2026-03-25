package com.example.platform.user;

import com.example.platform.cache.CachedResult;
import com.example.platform.user.dto.UpdateProfileRequest;
import com.example.platform.user.dto.UserProfileResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * UserController — REST controller cho user profile endpoints.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>GET /api/v1/users/{id}/profile — đọc profile (cache-aside, task 3.1)</li>
 *   <li>PUT /api/v1/users/{id}/profile — update profile (trigger version bump + invalidation)</li>
 * </ul>
 *
 * <p>Design: Thin Controller — business logic ở UserService.
 * X-Cache header dynamic từ CachedResult (HIT/MISS).
 */
@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /**
     * GET /api/v1/users/{id}/profile — Đọc user profile.
     *
     * <p>Cache strategy: Cache-aside, TTL 3 phút.
     * Cache versioning (task 4.4): key = user:{id}:v{version}:profile
     *
     * <p>Response header X-Cache: HIT (từ Redis) | MISS (từ DB, đã cache)
     */
    @GetMapping("/{id}/profile")
    public ResponseEntity<UserProfileResponse> getProfile(@PathVariable Long id) {
        CachedResult<UserProfileResponse> result = userService.getProfile(id);
        return ResponseEntity.ok()
                .header("X-Cache", result.status().name())
                .body(result.data());
    }

    /**
     * PUT /api/v1/users/{id}/profile — Update user profile.
     *
     * <p>Write operation → leader DB (task 2.3).
     * DB trigger tự bump version nếu data thực sự thay đổi.
     * Cache invalidation: delete stale cache key sau update.
     */
    @PutMapping("/{id}/profile")
    public ResponseEntity<UserProfileResponse> updateProfile(
            @PathVariable Long id,
            @Valid @RequestBody UpdateProfileRequest request) {
        UserProfileResponse profile = userService.updateProfile(id, request);
        return ResponseEntity.ok(profile);
    }
}
