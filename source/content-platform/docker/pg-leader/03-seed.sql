-- =============================================================================
-- Seed Data — Read-Heavy Content Delivery Platform
-- =============================================================================
-- Tạo dữ liệu test: 10,000 users + 100,000 contents + 100,000 metadata
-- Dùng generate_series() thay vì INSERT từng row → seed ~10-30s
--
-- Data distribution:
--   - 10,000 users: username = user_1..user_10000
--   - 100,000 contents: phân bố đều giữa 10,000 users (~10 bài/user)
--   - 10 hot content (id 1-10): view_count 1,000,000 - 10,000,000
--   - 99,990 normal content: view_count random 0 - 100,000
--   - Categories: tech, lifestyle, news, science, entertainment, sports, business
--
-- Reproducibility: setseed(0.42) → cùng random sequence mỗi lần chạy
-- =============================================================================

-- Fix random seed cho reproducible results
SELECT setseed(0.42);

-- ---------------------------------------------------------------------------
-- Seed Users: 10,000 records
-- ---------------------------------------------------------------------------
-- Tạo users với profile data đa dạng (cho cache versioning test)
-- version = 1 (default) — sẽ bump khi test cache versioning (task 4.4)
-- ---------------------------------------------------------------------------
INSERT INTO users (username, display_name, bio, avatar_url, version, created_at)
SELECT
    'user_' || i,
    -- Display name: kết hợp prefix + số
    (ARRAY['Alex', 'Jordan', 'Sam', 'Taylor', 'Morgan', 'Casey', 'Riley', 'Quinn', 'Avery', 'Dakota'])[1 + (i % 10)]
        || ' '
        || (ARRAY['Nguyen', 'Tran', 'Le', 'Pham', 'Hoang', 'Vu', 'Vo', 'Dang', 'Bui', 'Do'])[1 + ((i / 10) % 10)]
        || '_' || i,
    -- Bio: nhiều variante để test cache size
    CASE (i % 5)
        WHEN 0 THEN 'Software engineer passionate about distributed systems and scalability.'
        WHEN 1 THEN 'Full-stack developer. Building the future one commit at a time.'
        WHEN 2 THEN 'Tech lead at a startup. Love open source and community.'
        WHEN 3 THEN 'Graduate student researching cache optimization and read scaling.'
        ELSE 'Content creator and tech enthusiast. Always learning something new.'
    END,
    -- Avatar URL
    'https://avatars.example.com/u/' || i || '.jpg',
    -- Version (default 1)
    1,
    -- created_at: spread over 365 days
    NOW() - (random() * INTERVAL '365 days')
FROM generate_series(1, 10000) AS i;

-- ---------------------------------------------------------------------------
-- Seed Contents: 100,000 records
-- ---------------------------------------------------------------------------
-- Phân bố:
--   - 10 hot content (id 1-10): view_count cao, body dài → hot key candidates
--   - 99,990 normal content: view_count thấp, body vừa phải
--   - author_id: phân bố đều (1-10000), mỗi user ~10 bài
--   - status: 95% published, 3% draft, 2% archived
-- ---------------------------------------------------------------------------

-- Hot content trước (id 1-10) — dùng cho hot key testing
INSERT INTO contents (title, body, author_id, view_count, status, created_at)
SELECT
    'HOT: Viral Content #' || i || ' — Trending Topic That Everyone Is Talking About',
    -- Body dài để test cache size impact
    repeat(
        'This is a viral piece of content that has been shared millions of times. '
        || 'It covers trending topics in technology, science, and culture. '
        || 'The content is designed to simulate real-world hot content that receives '
        || 'disproportionate traffic compared to regular content. '
        || 'In a Zipf distribution, the top 1% of content receives about 50% of total traffic. '
        || 'This is paragraph ' || i || ' of the hot content. ',
        20  -- ~2KB body
    ),
    -- Hot content thuộc về user 1-10 (power users)
    i,
    -- view_count: 1M - 10M (hot key threshold)
    1000000 + (i * 900000),
    'published',
    -- Hot content được tạo gần đây (30 ngày)
    NOW() - (random() * INTERVAL '30 days')
FROM generate_series(1, 10) AS i;

-- Normal content (id 11-100000)
INSERT INTO contents (title, body, author_id, view_count, status, created_at)
SELECT
    -- Title đa dạng
    (ARRAY[
        'Understanding ', 'A Deep Dive into ', 'Getting Started with ',
        'Best Practices for ', 'The Complete Guide to ', 'How to Master ',
        'Introduction to ', 'Advanced ', 'Exploring ', 'Optimizing '
    ])[1 + (i % 10)]
    || (ARRAY[
        'Distributed Systems', 'Cache Optimization', 'Database Indexing',
        'Read Scaling', 'Content Delivery', 'Spring Boot', 'Redis Caching',
        'PostgreSQL Tuning', 'API Design', 'System Architecture',
        'Microservices', 'Docker Containers', 'Kubernetes Deployment',
        'Load Testing', 'Performance Tuning', 'Data Modeling',
        'Cloud Computing', 'DevOps Practices', 'Code Review', 'Team Leadership'
    ])[1 + (i % 20)]
    || ' — Part ' || ((i % 50) + 1),

    -- Body: 200-500 words (~1-2KB)
    repeat(
        'This article explores important concepts in software engineering. '
        || 'We discuss patterns and practices that are essential for building '
        || 'scalable systems. Content ID: ' || (i + 10) || '. ',
        5 + (i % 10)  -- variable length
    ),

    -- author_id: phân bố đều 1-10000
    1 + (i % 10000),

    -- view_count: long tail distribution
    -- 80% có < 10,000 views, 15% có 10k-50k, 5% có 50k-100k
    CASE
        WHEN random() < 0.80 THEN floor(random() * 10000)::BIGINT
        WHEN random() < 0.95 THEN floor(10000 + random() * 40000)::BIGINT
        ELSE floor(50000 + random() * 50000)::BIGINT
    END,

    -- Status distribution: 95% published, 3% draft, 2% archived
    CASE
        WHEN random() < 0.95 THEN 'published'
        WHEN random() < 0.98 THEN 'draft'
        ELSE 'archived'
    END,

    -- created_at: spread over 365 days
    NOW() - (random() * INTERVAL '365 days')
FROM generate_series(1, 99990) AS i;

-- ---------------------------------------------------------------------------
-- Seed Content Metadata: 100,000 records (1:1 với contents)
-- ---------------------------------------------------------------------------
-- Tags dùng TEXT[] — hỗ trợ GIN index cho array containment query
-- Categories: 7 loại phân bố đều
-- ---------------------------------------------------------------------------
INSERT INTO content_metadata (content_id, tags, category, word_count, read_time_minutes, created_at)
SELECT
    c.id,
    -- Tags: mỗi content có 1-4 tags
    (ARRAY[
        ARRAY['tech', 'programming'],
        ARRAY['tech', 'database', 'postgresql'],
        ARRAY['tech', 'caching', 'redis'],
        ARRAY['lifestyle', 'productivity'],
        ARRAY['news', 'trending'],
        ARRAY['science', 'research'],
        ARRAY['tech', 'devops', 'docker', 'kubernetes'],
        ARRAY['business', 'startup'],
        ARRAY['entertainment', 'media'],
        ARRAY['sports', 'fitness']
    ])[1 + (c.id % 10)],

    -- Category
    (ARRAY['tech', 'lifestyle', 'news', 'science', 'entertainment', 'sports', 'business'])[1 + (c.id % 7)],

    -- word_count: 200-2000 words
    200 + (c.id % 1800),

    -- read_time: word_count / 200 (average reading speed)
    GREATEST(1, (200 + (c.id % 1800)) / 200),

    c.created_at
FROM contents c;

-- ---------------------------------------------------------------------------
-- Verify seed data
-- ---------------------------------------------------------------------------
DO $$
DECLARE
    user_count    BIGINT;
    content_count BIGINT;
    meta_count    BIGINT;
    hot_count     BIGINT;
BEGIN
    SELECT count(*) INTO user_count FROM users;
    SELECT count(*) INTO content_count FROM contents;
    SELECT count(*) INTO meta_count FROM content_metadata;
    SELECT count(*) INTO hot_count FROM contents WHERE view_count >= 1000000;

    RAISE NOTICE '=== Seed Data Summary ===';
    RAISE NOTICE 'Users:          % records', user_count;
    RAISE NOTICE 'Contents:       % records', content_count;
    RAISE NOTICE 'Metadata:       % records', meta_count;
    RAISE NOTICE 'Hot content:    % records (view_count >= 1M)', hot_count;
    RAISE NOTICE '=========================';

    -- Assertions
    IF user_count < 10000 THEN
        RAISE EXCEPTION 'Expected >= 10,000 users, got %', user_count;
    END IF;
    IF content_count < 100000 THEN
        RAISE EXCEPTION 'Expected >= 100,000 contents, got %', content_count;
    END IF;
    IF hot_count < 10 THEN
        RAISE EXCEPTION 'Expected >= 10 hot contents, got %', hot_count;
    END IF;
END $$;
