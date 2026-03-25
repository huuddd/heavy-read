package com.example.platform.feed;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

/**
 * FeedEntry — JPA entity mapping tới materialized view feed_view.
 *
 * <p>Đây KHÔNG phải table — là materialized view (read-only).
 * Hibernate chỉ dùng cho SELECT, KHÔNG được INSERT/UPDATE/DELETE.
 *
 * <p>Tại sao dùng entity thay vì native query:
 * <ul>
 *   <li>Type-safe: compiler kiểm tra field names</li>
 *   <li>Mapping tự động: PG column → Java field</li>
 *   <li>Tương thích Spring Data JPA repository pattern — consistent với codebase</li>
 * </ul>
 *
 * <p>@Immutable: Hibernate hint rằng entity này read-only,
 * skip dirty checking → performance tốt hơn khi load nhiều entities.
 *
 * <p>Design: Separation of Concerns — FeedEntry mapping MV,
 * Content mapping table. Không reuse Content entity cho feed vì:
 * MV có fields denormalized (author_name, author_avatar_url) mà Content không có.
 */
@Entity
@Table(name = "feed_view")
@org.hibernate.annotations.Immutable
public class FeedEntry {

    @Id
    @Column(name = "content_id")
    private Long contentId;

    @Column(nullable = false)
    private String title;

    @Column(name = "author_id", nullable = false)
    private Long authorId;

    @Column(name = "author_name", nullable = false)
    private String authorName;

    @Column(name = "author_avatar_url")
    private String authorAvatarUrl;

    @Column(name = "view_count", nullable = false)
    private Long viewCount;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    // -- Constructors --

    protected FeedEntry() {
        // JPA requires no-arg constructor
    }

    // -- Getters (read-only, no setters) --

    public Long getContentId() {
        return contentId;
    }

    public String getTitle() {
        return title;
    }

    public Long getAuthorId() {
        return authorId;
    }

    public String getAuthorName() {
        return authorName;
    }

    public String getAuthorAvatarUrl() {
        return authorAvatarUrl;
    }

    public Long getViewCount() {
        return viewCount;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
