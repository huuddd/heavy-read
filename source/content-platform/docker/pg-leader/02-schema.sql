-- =============================================================================
-- Database Schema — Read-Heavy Content Delivery Platform
-- =============================================================================
-- File chạy tự động khi PG leader khởi tạo lần đầu
-- (nằm trong /docker-entrypoint-initdb.d/, thứ tự alphabetical: 02-*)
--
-- Design decisions:
--   - BIGSERIAL thay vì UUID: index performance tốt hơn (sequential vs random)
--   - TIMESTAMPTZ thay vì TIMESTAMP: tránh timezone bug khi multi-region
--   - Tách content_metadata: TTL cache khác nhau cho content vs metadata
--   - users.version column: phục vụ cache versioning (task 4.4)
--   - Indexes tạo SAU seed data (task 02-schema trước, 03-seed sau, 04-indexes sau cùng)
-- =============================================================================

-- ---------------------------------------------------------------------------
-- Table: users
-- ---------------------------------------------------------------------------
-- Mục đích: Lưu thông tin user profile
-- Read pattern: GET /api/v1/users/{id}/profile (cache versioning)
-- Write pattern: PUT /api/v1/users/{id}/profile (trigger version bump)
-- version column: dùng cho cache key versioning → user:{id}:v{version}:profile
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS users (
    id              BIGSERIAL       PRIMARY KEY,
    username        VARCHAR(50)     NOT NULL,
    display_name    VARCHAR(100)    NOT NULL,
    bio             TEXT            DEFAULT '',
    avatar_url      VARCHAR(500)    DEFAULT '',
    version         INTEGER         NOT NULL DEFAULT 1,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

-- Unique constraint trên username — dùng cho lookup
-- Tạo UNIQUE index đồng thời (không cần CREATE INDEX riêng)
ALTER TABLE users ADD CONSTRAINT uq_users_username UNIQUE (username);

-- ---------------------------------------------------------------------------
-- Table: contents
-- ---------------------------------------------------------------------------
-- Mục đích: Lưu nội dung chính (bài viết, media, etc.)
-- Read pattern: GET /api/v1/content/{id} — hot key candidate
-- Write pattern: POST /api/v1/content — trigger cache invalidation
-- view_count: dùng để xác định hot content cho load test
-- status: 'published' | 'draft' | 'archived' — filter khi query feed
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS contents (
    id              BIGSERIAL       PRIMARY KEY,
    title           VARCHAR(300)    NOT NULL,
    body            TEXT            NOT NULL,
    author_id       BIGINT          NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    view_count      BIGINT          NOT NULL DEFAULT 0,
    status          VARCHAR(20)     NOT NULL DEFAULT 'published',
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

-- ---------------------------------------------------------------------------
-- Table: content_metadata
-- ---------------------------------------------------------------------------
-- Mục đích: Metadata nhẹ, thay đổi ít → TTL cache dài hơn (30 phút)
-- Tách riêng khỏi contents vì:
--   1. TTL cache khác (30 phút vs 10 phút cho content)
--   2. Endpoint riêng: GET /api/v1/content/{id}/metadata
--   3. Feed query không cần metadata → tránh fetch thừa
-- tags dùng TEXT[] (PostgreSQL array) → hỗ trợ GIN index cho containment query
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS content_metadata (
    id                  BIGSERIAL       PRIMARY KEY,
    content_id          BIGINT          NOT NULL REFERENCES contents(id) ON DELETE CASCADE,
    tags                TEXT[]          DEFAULT '{}',
    category            VARCHAR(50)     NOT NULL DEFAULT 'general',
    word_count          INTEGER         NOT NULL DEFAULT 0,
    read_time_minutes   INTEGER         NOT NULL DEFAULT 1,
    created_at          TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);

-- Unique constraint: mỗi content chỉ có 1 metadata record
ALTER TABLE content_metadata ADD CONSTRAINT uq_metadata_content_id UNIQUE (content_id);

-- ---------------------------------------------------------------------------
-- Function: auto-update updated_at
-- ---------------------------------------------------------------------------
-- Trigger function tự động set updated_at = NOW() khi UPDATE
-- Tránh phải set manually trong application code → giảm bug
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_update_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Apply trigger cho tất cả tables
CREATE TRIGGER trg_users_updated_at
    BEFORE UPDATE ON users
    FOR EACH ROW EXECUTE FUNCTION fn_update_timestamp();

CREATE TRIGGER trg_contents_updated_at
    BEFORE UPDATE ON contents
    FOR EACH ROW EXECUTE FUNCTION fn_update_timestamp();

CREATE TRIGGER trg_metadata_updated_at
    BEFORE UPDATE ON content_metadata
    FOR EACH ROW EXECUTE FUNCTION fn_update_timestamp();

-- ---------------------------------------------------------------------------
-- Function: auto-increment users.version on profile update
-- ---------------------------------------------------------------------------
-- Tự động bump version khi UPDATE users → phục vụ cache versioning (task 4.4)
-- Cache key sẽ là: user:{id}:v{version}:profile
-- Version mới → cache key mới → key cũ tự expire theo TTL
-- ---------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_bump_user_version()
RETURNS TRIGGER AS $$
BEGIN
    -- Chỉ bump khi thực sự có thay đổi data (không bump nếu chỉ touch)
    IF NEW.display_name IS DISTINCT FROM OLD.display_name
       OR NEW.bio IS DISTINCT FROM OLD.bio
       OR NEW.avatar_url IS DISTINCT FROM OLD.avatar_url THEN
        NEW.version = OLD.version + 1;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_users_version_bump
    BEFORE UPDATE ON users
    FOR EACH ROW EXECUTE FUNCTION fn_bump_user_version();
