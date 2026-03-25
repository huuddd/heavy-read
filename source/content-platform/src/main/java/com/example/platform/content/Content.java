package com.example.platform.content;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

/**
 * Content — JPA entity cho bảng contents.
 *
 * <p>Đại diện cho nội dung chính trong hệ thống (bài viết, media, etc.).
 * Đây là entity được đọc nhiều nhất — hot key candidate cho cache layer.
 *
 * <p>Read pattern: GET /api/v1/content/{id} — cache-aside với Redis (task 3.1)
 * <p>Write pattern: POST /api/v1/content — trigger cache invalidation (task 3.3)
 *
 * <p>Design: Dùng field access (không dùng property access) theo JPA best practice.
 * Field access cho phép Hibernate proxy hoạt động đúng và tránh side effect
 * khi getter/setter có logic.
 *
 * <p>Clean Code: Entity chỉ chứa data mapping, KHÔNG chứa business logic.
 * Business logic nằm ở ContentService (Single Responsibility Principle).
 */
@Entity
@Table(name = "contents", indexes = {
    @Index(name = "idx_contents_author_id", columnList = "author_id"),
    @Index(name = "idx_contents_created_at_desc", columnList = "created_at DESC")
})
public class Content {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "author_id", nullable = false)
    private Long authorId;

    @Column(name = "view_count", nullable = false)
    private Long viewCount = 0L;

    @Column(nullable = false, length = 20)
    private String status = "published";

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    // -- Constructors --

    protected Content() {
        // JPA requires no-arg constructor
    }

    public Content(String title, String body, Long authorId) {
        this.title = title;
        this.body = body;
        this.authorId = authorId;
        this.viewCount = 0L;
        this.status = "published";
    }

    // -- Lifecycle callbacks --
    // Dùng JPA callback thay vì DB trigger cho portability
    // Tuy nhiên DB trigger (đã tạo ở task 1.2) vẫn là safety net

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

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public Long getAuthorId() {
        return authorId;
    }

    public void setAuthorId(Long authorId) {
        this.authorId = authorId;
    }

    public Long getViewCount() {
        return viewCount;
    }

    public void setViewCount(Long viewCount) {
        this.viewCount = viewCount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
