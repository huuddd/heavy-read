package com.example.platform.feed;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * FeedEntryRepository — Spring Data JPA repository cho feed_view materialized view.
 *
 * <p>Read-only repository — feed_view là materialized view, không support INSERT/UPDATE.
 * Chỉ có SELECT queries.
 *
 * <p>Queries tối ưu cho cursor-based pagination:
 * <ul>
 *   <li>findLatest: trang đầu — không cần cursor</li>
 *   <li>findBeforeCursor: trang tiếp — dùng created_at cursor</li>
 * </ul>
 *
 * <p>Sử dụng index idx_feed_view_created_at_desc → O(log n) cho mọi page.
 * Không cần JOIN — data đã denormalized trong MV.
 */
@Repository
public interface FeedEntryRepository extends JpaRepository<FeedEntry, Long> {

    /**
     * Feed trang đầu tiên — lấy N bài mới nhất.
     * Sử dụng index: idx_feed_view_created_at_desc
     */
    @Query("""
            SELECT f FROM FeedEntry f
            ORDER BY f.createdAt DESC
            """)
    List<FeedEntry> findLatest(Pageable pageable);

    /**
     * Feed cursor-based pagination — lấy N bài trước cursor.
     * WHERE created_at < :cursor → index scan, O(log n)
     */
    @Query("""
            SELECT f FROM FeedEntry f
            WHERE f.createdAt < :cursor
            ORDER BY f.createdAt DESC
            """)
    List<FeedEntry> findBeforeCursor(
            @Param("cursor") OffsetDateTime cursor,
            Pageable pageable
    );
}
