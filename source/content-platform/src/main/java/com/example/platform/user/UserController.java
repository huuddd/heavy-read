package com.example.platform.user;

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
 *   <li>GET /api/v1/users/{id}/profile — đọc profile (cần cache versioning)</li>
 *   <li>PUT /api/v1/users/{id}/profile — update profile (trigger version bump)</li>
 * </ul>
 *
 * <p>Design: Thin Controller — business logic ở UserService.
 * Profile là target cho cache versioning (task 4.4):
 * cache key = user:{id}:v{version}:profile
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
     * <p>Cache strategy (task 3.1+): Cache-aside, TTL 3 phút.
     * Cache versioning (task 4.4): key = user:{id}:v{version}:profile
     *
     * <p>Response header X-Cache: MISS (hiện tại) | HIT (sau task 3.1)
     */
    @GetMapping("/{id}/profile")
    public ResponseEntity<UserProfileResponse> getProfile(@PathVariable Long id) {
        UserProfileResponse profile = userService.getProfile(id);
        return ResponseEntity.ok()
                .header("X-Cache", "MISS")
                .body(profile);
    }

    /**
     * PUT /api/v1/users/{id}/profile — Update user profile.
     *
     * <p>Write operation → leader DB (task 2.3).
     * DB trigger tự bump version nếu data thực sự thay đổi.
     * Sau task 3.3: trigger cache invalidation.
     * Sau task 4.4: invalidation dựa trên versioned cache key.
     */
    @PutMapping("/{id}/profile")
    public ResponseEntity<UserProfileResponse> updateProfile(
            @PathVariable Long id,
            @Valid @RequestBody UpdateProfileRequest request) {
        UserProfileResponse profile = userService.updateProfile(id, request);
        return ResponseEntity.ok(profile);
    }
}
