package com.example.platform.content;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

/**
 * ContentMetadata — JPA entity cho bảng content_metadata.
 *
 * <p>Metadata nhẹ, thay đổi ít → TTL cache dài hơn (30 phút) so với content detail (10 phút).
 * Tách riêng khỏi Content entity vì:
 * <ul>
 *   <li>TTL cache khác nhau → tối ưu cache hit rate cho mỗi loại data</li>
 *   <li>Endpoint riêng: GET /api/v1/content/{id}/metadata</li>
 *   <li>Feed query không cần metadata → giảm data transfer</li>
 * </ul>
 *
 * <p>Design pattern: Separation of Concerns.
 * Content (heavy, thay đổi vừa) và Metadata (light, rất ổn định) có lifecycle khác nhau,
 * nên tách entity giúp cache strategy linh hoạt hơn.
 *
 * <p>tags dùng PostgreSQL TEXT[] array, mapping qua custom converter
 * hoặc Hibernate built-in array support.
 */
@Entity
@Table(name = "content_metadata")
public class ContentMetadata {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "content_id", nullable = false, unique = true)
    private Long contentId;

    // PostgreSQL TEXT[] → Java List<String>
    // Hibernate 6.x hỗ trợ native array mapping
    @Column(columnDefinition = "TEXT[]")
    private String[] tags = {};

    @Column(nullable = false, length = 50)
    private String category = "general";

    @Column(name = "word_count", nullable = false)
    private Integer wordCount = 0;

    @Column(name = "read_time_minutes", nullable = false)
    private Integer readTimeMinutes = 1;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    // -- Constructors --

    protected ContentMetadata() {
        // JPA requires no-arg constructor
    }

    public ContentMetadata(Long contentId, String category) {
        this.contentId = contentId;
        this.category = category;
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

    public Long getContentId() {
        return contentId;
    }

    public void setContentId(Long contentId) {
        this.contentId = contentId;
    }

    public String[] getTags() {
        return tags;
    }

    public void setTags(String[] tags) {
        this.tags = tags;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public Integer getWordCount() {
        return wordCount;
    }

    public void setWordCount(Integer wordCount) {
        this.wordCount = wordCount;
    }

    public Integer getReadTimeMinutes() {
        return readTimeMinutes;
    }

    public void setReadTimeMinutes(Integer readTimeMinutes) {
        this.readTimeMinutes = readTimeMinutes;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
