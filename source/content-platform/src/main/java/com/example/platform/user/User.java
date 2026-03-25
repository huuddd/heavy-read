package com.example.platform.user;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

/**
 * User — JPA entity cho bảng users.
 *
 * <p>Đại diện cho user profile trong hệ thống.
 * Profile cần cache versioning (task 4.4) để tránh race condition khi concurrent update.
 *
 * <p>Read pattern: GET /api/v1/users/{id}/profile — cache key: user:{id}:v{version}:profile
 * <p>Write pattern: PUT /api/v1/users/{id}/profile — trigger version bump + cache invalidation
 *
 * <p>version column: dùng cho cache key versioning.
 * Mỗi lần update profile (display_name, bio, avatar_url thay đổi) → version tự tăng
 * qua DB trigger fn_bump_user_version (task 1.2). JPA @Version KHÔNG dùng ở đây
 * vì @Version là optimistic locking, còn column version của ta là cache versioning —
 * hai mục đích khác nhau.
 *
 * <p>Clean Code: Entity class thuần data, business logic ở UserService.
 * SOLID — Single Responsibility: entity chỉ mapping DB ↔ Java object.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50, unique = true)
    private String username;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Column(columnDefinition = "TEXT")
    private String bio = "";

    @Column(name = "avatar_url", length = 500)
    private String avatarUrl = "";

    // Cache versioning column — KHÔNG dùng @Version (JPA optimistic locking)
    // Version này bump bởi DB trigger khi profile data thay đổi
    // Dùng cho cache key: user:{id}:v{version}:profile (task 4.4)
    @Column(nullable = false)
    private Integer version = 1;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    // -- Constructors --

    protected User() {
        // JPA requires no-arg constructor
    }

    public User(String username, String displayName) {
        this.username = username;
        this.displayName = displayName;
        this.version = 1;
    }

    // -- Lifecycle callbacks --

    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = OffsetDateTime.now();
    }

    // -- Getters & Setters --

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getBio() {
        return bio;
    }

    public void setBio(String bio) {
        this.bio = bio;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public void setAvatarUrl(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
