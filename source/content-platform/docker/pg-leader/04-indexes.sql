-- =============================================================================
-- Indexes — Read-Heavy Content Delivery Platform
-- =============================================================================
-- Tạo INDEXES SAU seed data — lý do:
--   1. INSERT 100k rows vào table có index → mỗi row phải update index → chậm hơn
--   2. CREATE INDEX trên table đã có data → PG build index 1 lần → nhanh hơn
--   3. Đây là best practice cho bulk data loading
--
-- Index strategy cho read-heavy system:
--   - B-tree: equality + range queries (default, đa năng nhất)
--   - Composite index: leftmost prefix rule — cột equality trước, sort/range sau
--   - GIN: array containment (tags), full-text search
--   - Partial index: chỉ index subset rows → nhỏ hơn, nhanh hơn
--
-- Đo lường trước/sau index: xem EXPLAIN ANALYZE ở cuối file
-- =============================================================================

-- ---------------------------------------------------------------------------
-- Contents indexes
-- ---------------------------------------------------------------------------

-- 1. author_id: lookup tất cả content của 1 user
--    Query: WHERE author_id = ?
--    Dùng cho: GET /api/v1/users/{id}/content, feed generation
CREATE INDEX idx_contents_author_id
    ON contents (author_id);

-- 2. created_at DESC: sort content theo thời gian (mới nhất trước)
--    Query: ORDER BY created_at DESC
--    Dùng cho: GET /api/v1/feed (global feed)
--    Tại sao DESC explicit: PG scan backward index chậm hơn forward scan
CREATE INDEX idx_contents_created_at_desc
    ON contents (created_at DESC);

-- 3. COMPOSITE: (author_id, created_at DESC) — INDEX QUAN TRỌNG NHẤT
--    Query: WHERE author_id IN (...) ORDER BY created_at DESC
--    Dùng cho: Feed query — lấy bài mới nhất của nhiều user
--    Tại sao cột này theo thứ tự này:
--      - author_id trước (equality condition) → PG dùng index để filter
--      - created_at DESC sau (sort condition) → PG dùng index để sort, KHÔNG cần filesort
--    Nếu đảo ngược (created_at, author_id) → PG KHÔNG dùng được cho WHERE author_id = ?
CREATE INDEX idx_contents_author_created
    ON contents (author_id, created_at DESC);

-- 4. status: filter published content
--    Partial index: chỉ index rows status = 'published' (~95% rows)
--    Tại sao partial: 95% rows là published → full index gần như = table scan
--    Partial index nhỏ hơn nhưng vẫn hữu ích cho filter draft/archived
CREATE INDEX idx_contents_status_published
    ON contents (created_at DESC)
    WHERE status = 'published';

-- 5. view_count DESC: tìm hot content (top viewed)
--    Dùng cho: trending/popular feed, hot key detection
CREATE INDEX idx_contents_view_count_desc
    ON contents (view_count DESC);

-- ---------------------------------------------------------------------------
-- Content Metadata indexes
-- ---------------------------------------------------------------------------

-- 6. content_id: JOIN content ↔ metadata (unique đã tạo ở schema)
--    Không cần tạo thêm vì UNIQUE constraint đã tạo implicit B-tree index

-- 7. category: filter content by category
--    Query: WHERE category = ?
CREATE INDEX idx_metadata_category
    ON content_metadata (category);

-- 8. tags: GIN index cho array containment query
--    Query: WHERE tags @> '{tech}'  (tìm content có tag 'tech')
--    GIN (Generalized Inverted Index): index từng element trong array
--    Hiệu quả hơn B-tree cho array search (B-tree chỉ match full array)
CREATE INDEX idx_metadata_tags
    ON content_metadata USING GIN (tags);

-- ---------------------------------------------------------------------------
-- Users indexes
-- ---------------------------------------------------------------------------

-- username unique đã tạo ở schema (uq_users_username)
-- Không cần index thêm cho users vì primary key (id) đã có index

-- ---------------------------------------------------------------------------
-- EXPLAIN ANALYZE — Đo lường hiệu quả index
-- ---------------------------------------------------------------------------
-- Chạy sau khi seed data + create index để verify
-- Kết quả sẽ được ghi vào doc task 2.1

-- Query 1: Lấy content by ID (primary key — luôn nhanh)
-- EXPLAIN ANALYZE SELECT * FROM contents WHERE id = 50000;

-- Query 2: Feed query — TRƯỚC khi có composite index sẽ dùng Seq Scan
-- SAU khi có idx_contents_author_created → Index Scan
-- EXPLAIN ANALYZE
-- SELECT c.id, c.title, c.created_at
-- FROM contents c
-- WHERE c.author_id IN (1, 2, 3, 4, 5)
--   AND c.status = 'published'
-- ORDER BY c.created_at DESC
-- LIMIT 20;

-- Query 3: Hot content lookup
-- EXPLAIN ANALYZE SELECT * FROM contents WHERE view_count >= 1000000;

-- Query 4: Tag search
-- EXPLAIN ANALYZE SELECT cm.content_id FROM content_metadata cm WHERE cm.tags @> ARRAY['tech'];

-- ---------------------------------------------------------------------------
-- Statistics update
-- ---------------------------------------------------------------------------
-- ANALYZE cập nhật statistics cho query planner — BẮT BUỘC sau bulk insert
-- Nếu không ANALYZE, PG planner có thể chọn sai execution plan
ANALYZE users;
ANALYZE contents;
ANALYZE content_metadata;
