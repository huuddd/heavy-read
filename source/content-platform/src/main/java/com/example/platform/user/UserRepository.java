package com.example.platform.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * UserRepository — Spring Data JPA repository cho User entity.
 *
 * <p>User profile là target cho cache versioning (task 4.4).
 * Cache key format: user:{id}:v{version}:profile
 *
 * <p>findByUsername dùng unique index uq_users_username → O(log n).
 */
@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    /**
     * Tìm user theo username.
     * Sử dụng unique index uq_users_username → O(log n)
     */
    Optional<User> findByUsername(String username);
}
