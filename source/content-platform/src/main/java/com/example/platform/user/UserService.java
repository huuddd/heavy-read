package com.example.platform.user;

import com.example.platform.common.ResourceNotFoundException;
import com.example.platform.user.dto.UpdateProfileRequest;
import com.example.platform.user.dto.UserProfileResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * UserService — Business logic cho user profile domain.
 *
 * <p>Trách nhiệm:
 * <ul>
 *   <li>Đọc user profile — GET /api/v1/users/{id}/profile</li>
 *   <li>Update user profile — PUT /api/v1/users/{id}/profile</li>
 * </ul>
 *
 * <p>Design decisions:
 * <ul>
 *   <li>Profile update trigger DB trigger fn_bump_user_version (task 1.2)
 *       → version tự tăng → cache versioning (task 4.4)</li>
 *   <li>Cache sẽ thêm ở getProfile() — task 3.1</li>
 *   <li>Cache invalidation sẽ thêm ở updateProfile() — task 3.3</li>
 *   <li>Partial update: chỉ update field non-null trong request</li>
 * </ul>
 *
 * <p>SOLID — Single Responsibility: UserService chỉ xử lý user profile.
 * Không chứa feed logic hay content logic.
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * Lấy user profile by ID.
     *
     * <p>Flow hiện tại (chưa có cache):
     * Request → DB query → map to DTO → response
     *
     * <p>Flow sau task 3.1 + 4.4:
     * Request → Check Redis key user:{id}:v{version}:profile → HIT: return
     * → MISS: DB query → SET versioned key → return
     *
     * @param id User ID
     * @return UserProfileResponse DTO
     * @throws ResourceNotFoundException nếu user không tồn tại
     */
    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(Long id) {
        log.debug("Fetching user profile: id={}", id);

        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));

        return mapToResponse(user);
    }

    /**
     * Update user profile — partial update.
     *
     * <p>Chỉ update field non-null trong request.
     * DB trigger fn_bump_user_version sẽ tự động tăng version
     * nếu display_name, bio, hoặc avatar_url thay đổi.
     *
     * <p>Sau task 3.3: method này sẽ trigger cache invalidation.
     * Sau task 4.4: invalidation sẽ dựa trên versioned cache key.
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

        log.info("User profile updated: id={}, version={}", user.getId(), user.getVersion());

        // TODO (task 3.3): Cache invalidation — delete user:{id}:profile
        // TODO (task 4.4): Cache versioning — delete old version key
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
