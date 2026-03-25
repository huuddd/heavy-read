package com.example.platform.user;

import com.example.platform.cache.CacheKeyBuilder;
import com.example.platform.cache.CacheService;
import com.example.platform.cache.CachedResult;
import com.example.platform.cache.CacheTtlProperties;
import com.example.platform.common.ResourceNotFoundException;
import com.example.platform.user.dto.UpdateProfileRequest;
import com.example.platform.user.dto.UserProfileResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.TimeUnit;

/**
 * UserService — Business logic cho user profile domain + cache-aside pattern.
 *
 * <p>Trách nhiệm:
 * <ul>
 *   <li>Đọc user profile — cache-aside: Redis → DB fallback</li>
 *   <li>Update user profile — write + cache invalidation</li>
 * </ul>
 *
 * <p>Cache-aside flow (task 3.1):
 * <pre>
 *   GET → CacheService.get(user:{id}:profile) → HIT: return
 *                                              → MISS: DB query → SET → return
 * </pre>
 *
 * <p>Cache key: user:{id}:profile — TTL 3 phút.
 * Task 4.4 sẽ thêm version: user:{id}:v{version}:profile.
 *
 * <p>SOLID — Single Responsibility: UserService chỉ xử lý user profile.
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final CacheService cacheService;
    private final CacheTtlProperties ttlProperties;

    public UserService(UserRepository userRepository,
                       CacheService cacheService,
                       CacheTtlProperties ttlProperties) {
        this.userRepository = userRepository;
        this.cacheService = cacheService;
        this.ttlProperties = ttlProperties;
    }

    /**
     * Lấy user profile by ID — cache-aside pattern.
     *
     * <p>Flow:
     * 1. Check Redis (key = user:{id}:profile) → HIT: return immediately
     * 2. MISS: query PostgreSQL follower (via @Transactional readOnly)
     * 3. SET vào Redis với TTL 3 phút
     * 4. Return CachedResult chứa data + HIT/MISS status
     *
     * @param id User ID
     * @return CachedResult chứa UserProfileResponse + CacheStatus
     * @throws ResourceNotFoundException nếu user không tồn tại
     */
    @Transactional(readOnly = true)
    public CachedResult<UserProfileResponse> getProfile(Long id) {
        String cacheKey = CacheKeyBuilder.userProfile(id);

        // 1. Check Redis cache
        UserProfileResponse cached = cacheService.get(cacheKey, UserProfileResponse.class);
        if (cached != null) {
            return CachedResult.hit(cached);
        }

        // 2. Cache MISS → query DB
        log.debug("Cache MISS for user:{}:profile, querying DB", id);

        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));

        UserProfileResponse response = mapToResponse(user);

        // 3. SET vào Redis cache
        cacheService.set(cacheKey, response, ttlProperties.getUserProfileMinutes(), TimeUnit.MINUTES);

        return CachedResult.miss(response);
    }

    /**
     * Update user profile — partial update + cache invalidation.
     *
     * <p>Chỉ update field non-null trong request.
     * DB trigger fn_bump_user_version tự tăng version.
     *
     * <p>Cache invalidation: delete old cache key sau update.
     * Task 4.4 sẽ dùng versioned key để invalidation chính xác hơn.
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
        // Refresh entity để lấy version mới từ DB
        userRepository.flush();

        // Cache invalidation — delete stale cache
        // Đảm bảo next read sẽ query DB lấy data mới
        String cacheKey = CacheKeyBuilder.userProfile(id);
        cacheService.delete(cacheKey);

        log.info("User profile updated: id={}, version={}", user.getId(), user.getVersion());

        // TODO (task 4.4): Cache versioning — delete old version key, set new version key
        return mapToResponse(user);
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
