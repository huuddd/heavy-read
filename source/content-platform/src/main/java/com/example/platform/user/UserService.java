package com.example.platform.user;

import com.example.platform.cache.CacheKeyBuilder;
import com.example.platform.cache.CachedResult;
import com.example.platform.cache.CacheTtlProperties;
import com.example.platform.cache.VersionedCacheService;
import com.example.platform.common.ResourceNotFoundException;
import com.example.platform.user.dto.UpdateProfileRequest;
import com.example.platform.user.dto.UserProfileResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.TimeUnit;

/**
 * UserService — Business logic cho user profile domain + versioned cache-aside.
 *
 * <p>Trách nhiệm:
 * <ul>
 *   <li>Đọc user profile — versioned cache-aside: version lookup → Redis → DB fallback</li>
 *   <li>Update user profile — write + proactive populate new versioned key</li>
 * </ul>
 *
 * <p>Versioned cache-aside flow (task 3.1 + 4.4):
 * <pre>
 *   GET → findVersionById(id) → version=3
 *       → VersionedCacheService.get("user:7:v3:profile") → HIT: return
 *                                                        → MISS: DB query → SET → return
 *
 *   PUT → UPDATE DB → trigger bump v3→v4
 *       → SET "user:7:v4:profile" (proactive populate)
 *       → "user:7:v3:profile" orphaned → tự expire via TTL
 * </pre>
 *
 * <p>Tại sao versioning: tránh race condition khi 2 concurrent PUT cùng user.
 * Mỗi version = unique key → concurrent writes ghi vào key khác nhau → không conflict.
 *
 * <p>SOLID — Single Responsibility: UserService chỉ xử lý user profile.
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final VersionedCacheService versionedCacheService;
    private final CacheTtlProperties ttlProperties;

    public UserService(UserRepository userRepository,
                       VersionedCacheService versionedCacheService,
                       CacheTtlProperties ttlProperties) {
        this.userRepository = userRepository;
        this.versionedCacheService = versionedCacheService;
        this.ttlProperties = ttlProperties;
    }

    /**
     * Lấy user profile by ID — versioned cache-aside pattern.
     *
     * <p>Flow (task 3.1 + 4.4):
     * 1. Lightweight version lookup: SELECT version FROM users WHERE id=:id (~0.1ms)
     * 2. Build versioned key: user:{id}:v{version}:profile
     * 3. Check Redis → HIT: return immediately
     * 4. MISS: full DB query → SET versioned key TTL 3 phút → return
     *
     * <p>Race-safe: reader luôn đọc theo latest version từ DB → luôn correct.
     *
     * @param id User ID
     * @return CachedResult chứa UserProfileResponse + CacheStatus
     * @throws ResourceNotFoundException nếu user không tồn tại
     */
    @Transactional(readOnly = true)
    public CachedResult<UserProfileResponse> getProfile(Long id) {
        // 1. Lightweight version lookup — chỉ 1 column, ~0.1ms
        Integer version = userRepository.findVersionById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));

        // 2. Build versioned cache key
        String versionedKey = CacheKeyBuilder.versionedUserProfile(id, version);

        // 3. Check Redis cache
        UserProfileResponse cached = versionedCacheService.get(versionedKey, UserProfileResponse.class);
        if (cached != null) {
            return CachedResult.hit(cached);
        }

        // 4. Cache MISS → full DB query
        log.debug("Cache MISS for user:{}:v{}:profile, querying DB", id, version);

        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));

        UserProfileResponse response = mapToResponse(user);

        // 5. SET versioned key
        versionedCacheService.set(versionedKey, response,
                ttlProperties.getUserProfileMinutes(), TimeUnit.MINUTES);

        return CachedResult.miss(response);
    }

    /**
     * Update user profile — partial update + proactive versioned cache populate.
     *
     * <p>Flow (task 4.4):
     * 1. UPDATE users SET ... → DB trigger bump version (v3 → v4)
     * 2. SET "user:7:v4:profile" = newData, TTL=3min (proactive warm cache)
     * 3. "user:7:v3:profile" orphaned → tự expire via TTL (no explicit delete needed)
     *
     * <p>Race-safe: Thread A write v2 key, Thread B write v3 key → DIFFERENT KEYS.
     * Reader luôn SELECT version từ DB → luôn đọc latest key.
     *
     * @param id User ID
     * @param request Partial update request
     * @return UserProfileResponse DTO với version mới
     * @throws ResourceNotFoundException nếu user không tồn tại
     */
    @Transactional
    public UserProfileResponse updateProfile(Long id, UpdateProfileRequest request) {
        log.info("Updating user profile: id={}", id);

        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));

        // Partial update — chỉ update field non-null
        if (request.displayName() != null) {
            user.setDisplayName(request.displayName());
        }
        if (request.bio() != null) {
            user.setBio(request.bio());
        }
        if (request.avatarUrl() != null) {
            user.setAvatarUrl(request.avatarUrl());
        }

        user = userRepository.save(user);

        // Sau save, DB trigger đã bump version (nếu có thay đổi thực sự)
        // Flush để đảm bảo trigger đã chạy + refresh version
        userRepository.flush();

        UserProfileResponse response = mapToResponse(user);

        // Proactive populate: SET new versioned key ngay → next read sẽ HIT
        // Old versioned key (v-1) orphaned → tự expire theo TTL → no explicit delete
        String newVersionedKey = CacheKeyBuilder.versionedUserProfile(id, user.getVersion());
        versionedCacheService.set(newVersionedKey, response,
                ttlProperties.getUserProfileMinutes(), TimeUnit.MINUTES);

        log.info("User profile updated: id={}, version={}, cacheKey={}",
                user.getId(), user.getVersion(), newVersionedKey);

        return response;
    }

    // -- Private mapping method --

    private UserProfileResponse mapToResponse(User user) {
        return new UserProfileResponse(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getBio(),
                user.getAvatarUrl(),
                user.getVersion(),
                user.getCreatedAt()
        );
    }
}
