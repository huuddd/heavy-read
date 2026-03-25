package com.example.platform.content;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * ContentRepository — Spring Data JPA repository cho Content entity.
 *
 * <p>Kế thừa JpaRepository cung cấp sẵn CRUD operations:
 * findById, findAll, save, delete, count, etc.
 *
 * <p>Custom queries dùng index đã tạo ở task 1.2:
 * <ul>
 *   <li>idx_contents_author_created: (author_id, created_at DESC) — feed query</li>
 *   <li>idx_contents_status_published: partial index cho published content</li>
 *   <li>idx_contents_created_at_desc: sort feed theo thời gian</li>
 * </ul>
 *
 * <p>Design pattern: Repository Pattern (DDD).
 * Repository là abstraction layer giữa domain logic và data access,
 * cho phép thay đổi data source (PG → MongoDB) mà không ảnh hưởng service layer.
 */
@Repository
public interface ContentRepository extends JpaRepository<Content, Long> {

    /**
     * Feed query — cursor-based pagination.
     * Lấy published content mới nhất, cursor = createdAt của item cuối page trước.
     *
     * <p>Sử dụng index: idx_contents_status_published (created_at DESC WHERE status = 'published')
     * <p>Cursor-based: WHERE created_at < :cursor → O(log n) cho mọi page
     * (offset-based phải skip N rows → O(n) cho page N)
     */
    @Query("""
            SELECT c FROM Content c
            WHERE c.status = 'published'
              AND c.createdAt < :cursor
            ORDER BY c.createdAt DESC
            """)
    List<Content> findPublishedBeforeCursor(
            @Param("cursor") OffsetDateTime cursor,
            Pageable pageable
    );

    /**
     * Feed query — trang đầu tiên (không có cursor).
     */
    @Query("""
            SELECT c FROM Content c
            WHERE c.status = 'published'
            ORDER BY c.createdAt DESC
            """)
    List<Content> findPublishedLatest(Pageable pageable);

    /**
     * Tìm content theo author — dùng index idx_contents_author_id.
     */
    List<Content> findByAuthorIdAndStatusOrderByCreatedAtDesc(
            Long authorId, String status, Pageable pageable
    );
}
