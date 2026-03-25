-- =============================================================================
-- 05-materialized-view.sql — Materialized View cho Feed Denormalization
-- =============================================================================
-- Task 2.2: Tạo materialized view join contents + users → denormalized feed
--
-- Tại sao Materialized View:
--   - Feed query cần JOIN contents + users mỗi request → chậm khi data lớn
--   - MV pre-compute kết quả JOIN → đọc nhanh như single table scan
--   - REFRESH CONCURRENTLY → không block read trong khi refresh
--
-- Thứ tự chạy: sau 04-indexes.sql (data + indexes đã sẵn sàng)
-- =============================================================================

-- ---------------------------------------------------------------------------
-- Materialized View: feed_view
-- ---------------------------------------------------------------------------
-- Join contents + users → denormalized feed data
-- Chỉ lấy published content → partial dataset, nhẹ hơn full table
-- Pre-sorted by created_at DESC → feed query không cần sort lại
-- ---------------------------------------------------------------------------
CREATE MATERIALIZED VIEW IF NOT EXISTS feed_view AS
SELECT
    c.id          AS content_id,
    c.title,
    c.author_id,
    u.display_name AS author_name,
    u.avatar_url   AS author_avatar_url,
    c.view_count,
    c.created_at,
    c.updated_at
FROM contents c
JOIN users u ON c.author_id = u.id
WHERE c.status = 'published'
ORDER BY c.created_at DESC;

-- ---------------------------------------------------------------------------
-- Indexes trên Materialized View
-- ---------------------------------------------------------------------------
-- UNIQUE INDEX: bắt buộc cho REFRESH MATERIALIZED VIEW CONCURRENTLY
-- Không có unique index → REFRESH CONCURRENTLY sẽ fail
-- ---------------------------------------------------------------------------
CREATE UNIQUE INDEX IF NOT EXISTS idx_feed_view_content_id
    ON feed_view (content_id);

-- Index cho cursor-based pagination: WHERE created_at < :cursor ORDER BY created_at DESC
CREATE INDEX IF NOT EXISTS idx_feed_view_created_at_desc
    ON feed_view (created_at DESC);

-- Index cho user-specific feed (optional): GET /api/v1/users/{id}/feed
CREATE INDEX IF NOT EXISTS idx_feed_view_author_id
    ON feed_view (author_id, created_at DESC);

-- ---------------------------------------------------------------------------
-- Verify
-- ---------------------------------------------------------------------------
DO $$
DECLARE
    mv_count BIGINT;
BEGIN
    SELECT count(*) INTO mv_count FROM feed_view;
    RAISE NOTICE '✅ feed_view created with % rows', mv_count;

    IF mv_count < 90000 THEN
        RAISE WARNING '⚠️  feed_view has fewer rows than expected (< 90000). Check contents.status distribution.';
    END IF;
END $$;

-- ---------------------------------------------------------------------------
-- Helper function: refresh materialized view
-- ---------------------------------------------------------------------------
-- Dùng bởi Spring @Scheduled job hoặc gọi manual
-- CONCURRENTLY: không block SELECT trong khi refresh
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION refresh_feed_view()
RETURNS void
LANGUAGE plpgsql
AS $$
BEGIN
    REFRESH MATERIALIZED VIEW CONCURRENTLY feed_view;
    RAISE NOTICE 'feed_view refreshed at %', now();
END;
$$;
