package com.example.platform.content;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * ContentMetadataRepository — Spring Data JPA repository cho ContentMetadata entity.
 *
 * <p>Metadata và Content có quan hệ 1:1 (unique constraint trên content_id).
 * findByContentId là query chính — dùng cho GET /api/v1/content/{id}/metadata.
 *
 * <p>TTL cache cho metadata dài hơn content (30 phút vs 10 phút) vì metadata
 * rất ổn định, ít thay đổi.
 */
@Repository
public interface ContentMetadataRepository extends JpaRepository<ContentMetadata, Long> {

    /**
     * Tìm metadata theo content ID.
     * Spring Data tự generate query: SELECT * FROM content_metadata WHERE content_id = ?
     * Sử dụng index uq_metadata_content_id (unique B-tree) → O(log n)
     */
    Optional<ContentMetadata> findByContentId(Long contentId);
}
