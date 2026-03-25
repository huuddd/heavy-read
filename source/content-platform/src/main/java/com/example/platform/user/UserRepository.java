package com.example.platform.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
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

    /**
     * Lightweight version lookup — chỉ SELECT 1 column.
     *
     * <p>Dùng cho cache versioning (task 4.4): cần biết version
     * TRƯỚC khi build cache key → quyết định GET key nào.
     *
     * <p>Cost: ~0.1ms (indexed PK lookup, 1 integer column).
     *
     * @param id User ID
     * @return version number hoặc null nếu user không tồn tại
     */
    @Query("SELECT u.version FROM User u WHERE u.id = :id")
    Optional<Integer> findVersionById(@Param("id") Long id);
}
