# Implementation Plan — Read-Heavy Content Delivery Platform

> **Capstone Thạc sĩ Kỹ thuật Phần mềm**
> Thiết kế và Hiện thực một Read-Heavy Content Delivery Platform ở Quy mô Lớn

---

## Mục tiêu học tập

- Hiểu tại sao **read scaling** luôn là vấn đề đầu tiên khi hệ thống lớn lên — DB là shared resource, đọc không scale thì toàn bộ tắc
- Nắm vững **cache-aside pattern** và lý do nó phù hợp hơn write-through cho read-heavy system
- Trải nghiệm thực tế **hot key problem** — hiểu tại sao nó "phá vỡ giả định" của cache thông thường
- Hiểu bản chất **cache stampede** — hệ thống tự DDoS chính mình khi TTL hết hạn đồng loạt
- Nắm **cache versioning** để tránh race condition khi concurrent update
- Phân biệt được **CDN edge cache** vs **application-level cache** — khác nhau về bản chất, không chỉ vị trí
- Biết khi nào **KHÔNG nên dùng** read scaling patterns (write-heavy, strong consistency, real-time collab)
- Có benchmark số liệu thực (p50/p95/p99) để lập luận trong vấn đáp — không có số liệu = không có luận điểm

---

## Coverage Map — 8 Vấn đề bắt buộc của đề bài

| # | Vấn đề đề bài (Section 4.x) | Task implement | Task benchmark | Task báo cáo |
|---|---|---|---|---|
| 1 | **4.1** Read Scaling Fundamentals — Index, materialized view, đo query time | 1.2, 2.1, 2.2 | 6.1 (B1 baseline) | 6.3 §3.1 |
| 2 | **4.2** Read Replicas — Streaming replication, routing, replication lag | 1.1, 2.3 | 6.1 (B1) | 6.3 §3.2 |
| 3 | **4.3** External Caching — Cache-aside, TTL strategy, invalidation | 3.1, 3.2, 3.3 | 6.1 (B1 cold/warm) | 6.3 §3.3 |
| 4 | **4.4** Hot Key Problem — Coalescing + fanout + local cache (≥2/3) | 4.1, 4.2 | 6.2 (B2, B3) | 6.3 §4.1–4.3 |
| 5 | **4.5** Cache Stampede — Mô phỏng + phân tích 2 + implement 1 | 4.3 | 6.2 (B4) | 6.3 §4.1–4.3 |
| 6 | **4.6** Cache Versioning — Key versioning, race condition proof | 4.4 | — | 6.3 §5 |
| 7 | **4.7** CDN & Global Reads — Signed URL, Cache-Control, edge flow | 5.1 | 6.2 (B5) | 6.3 §6 |
| 8 | **4.8** Giới hạn Read Scaling — Lập luận (không code) | — | — | 6.3 §7 |

**Kết luận:** Tổng cộng **18 task**, mỗi vấn đề đề bài được cover bởi ít nhất 1 task implement + phần tương ứng trong báo cáo.

---

## Dependency Graph — Tổng quan

```
Tầng 0: Infrastructure (phải xong trước mọi thứ)
  1.1 Docker Compose ──→ 1.2 Schema + Seed ──→ 1.3 Spring Boot Scaffold
       │                       │                        │
       ▼                       ▼                        ▼
Tầng 1: Core API (cần infra hoạt động)
  2.1 CRUD + Indexing ──→ 2.2 Materialized View/Feed ──→ 2.3 Read Replica Routing
                                                              │
                                                              ▼
Tầng 2: Cache Layer (cần API + DB ổn định)
  3.1 Cache-Aside Redis ──→ 3.2 TTL Strategy ──→ 3.3 Cache Invalidation
                                                        │
                                                        ▼
Tầng 3: Advanced Cache (cần cache cơ bản hoạt động)
  4.1 Hot Key Coalescing ──→ 4.2 Key Fanout ──→ 4.3 Cache Stampede ──→ 4.4 Cache Versioning
                                                                              │
                                                                              ▼
Tầng 4: CDN + Deployment
  5.1 Signed URL + Cache-Control ──→ 5.2 Kubernetes Deployment
                                           │
                                           ▼
Tầng 5: Benchmark + Report
  6.1 Load Test Scripts ──→ 6.2 Benchmark Tables ──→ 6.3 Architecture Report
```

---

## Tầng 0 — Infrastructure & Setup

> **Mục tiêu:** Toàn bộ stack chạy được bằng `docker-compose up`. Có data để test.

- [x] **1.1 Docker Compose Setup** | Độ khó: **S** (~2h)
  - **Output:** `docker-compose.yml` với PostgreSQL leader + 1 follower (streaming replication) + Redis 7 + Spring Boot app
  - **Chi tiết:**
    - PG leader: port 5432, PG follower: port 5433
    - Redis standalone: port 6379
    - Network: tất cả trong 1 Docker network
    - Health check cho mỗi service
  - **Verify:** `docker-compose up` chạy thành công, `psql` connect được cả 2 node

- [x] **1.2 Database Schema + Seed Data** | Độ khó: **M** (~3h)
  - **Output:** Schema cho content, users, feed + script seed 100k content + 10k users + 10 hot content
  - **Chi tiết:**
    - Table: `contents` (id, title, body, author_id, view_count, created_at, updated_at)
    - Table: `users` (id, username, display_name, bio, avatar_url, version, created_at, updated_at)
    - Table: `content_metadata` (content_id, tags, category, word_count, read_time)
    - Index trên: `contents.author_id`, `contents.created_at`, `users.username`
    - Composite index: `(author_id, created_at DESC)` cho feed query
    - 10 hot content có `view_count > 1,000,000`
  - **Verify:** `SELECT count(*) FROM contents` = 100,000

- [x] **1.3 Spring Boot Project Scaffold** | Độ khó: **S** (~2h)
  - **Output:** `pom.xml`, package structure chuẩn, health endpoint `/actuator/health`
  - **Chi tiết:**
    - Spring Boot 3.x, Java 17+
    - Dependencies: spring-boot-starter-web, spring-boot-starter-data-jpa, spring-boot-starter-data-redis, spring-boot-starter-actuator, postgresql driver, caffeine
    - Package: `com.example.platform.{config, content, user, feed, cache, cdn, common}`
    - `application.yml` với datasource config (leader + follower)
  - **Verify:** App start thành công, `/actuator/health` trả về UP

---

## Tầng 1 — Core API + Read Scaling Fundamentals

> **Mục tiêu:** API hoạt động, query DB đã được tối ưu. Đây là baseline trước khi thêm cache.
> **Giải quyết vấn đề đề bài:** §4.1 Read Scaling Fundamentals, §4.2 Read Replicas

- [x] **2.1 CRUD Endpoints + Indexing** | Độ khó: **M** (~4h)
  - **Output:** 6 endpoints theo đề bài + đo query time trước/sau index
  - **Endpoints:**
    - `GET /api/v1/content/{id}` — đọc nội dung chính
    - `GET /api/v1/content/{id}/metadata` — metadata nhẹ
    - `GET /api/v1/users/{id}/profile` — user profile
    - `GET /api/v1/feed` — feed tổng hợp (paginated)
    - `POST /api/v1/content` — tạo nội dung
    - `PUT /api/v1/users/{id}/profile` — update profile
  - **Indexing:**
    - B-tree index trên `contents(author_id)`, `contents(created_at DESC)`
    - Composite index `contents(author_id, created_at DESC)` cho feed
    - GIN index trên `content_metadata(tags)` nếu dùng JSONB
  - **Đo lường:** `EXPLAIN ANALYZE` trước/sau index → ghi vào doc
  - **Verify:** Tất cả 6 endpoints trả response đúng

- [x] **2.2 Materialized View / Denormalized Feed** | Độ khó: **M** (~3h)
  - **Output:** Feed query không JOIN runtime — dùng materialized view hoặc denormalized table
  - **Chi tiết:**
    - Tạo `materialized view feed_view` JOIN contents + users + metadata
    - Hoặc denormalized table `feed_entries` được populate bằng trigger/scheduled job
    - `REFRESH MATERIALIZED VIEW CONCURRENTLY` (cần unique index)
    - Feed endpoint query trực tiếp từ view/table — không JOIN
  - **Đo lường:** Query time feed trước/sau materialized view
  - **Verify:** `GET /api/v1/feed` trả kết quả < 50ms trên 100k records

- [x] **2.3 Read Replica Routing** | Độ khó: **M** (~4h)
  - **Output:** Write → leader, Read → follower qua `AbstractRoutingDataSource`
  - **Chi tiết:**
    - `RoutingDataSource extends AbstractRoutingDataSource`
    - `@Transactional(readOnly = true)` → route sang follower
    - `@Transactional` (write) → route sang leader
    - Custom annotation `@ReadOnlyQuery` (optional)
  - **Đo lường:** Log nào query đi leader, nào đi follower
  - **Verify:** POST/PUT đi leader, GET đi follower (kiểm tra qua PG log)

---

## Tầng 2 — Cache Layer (Core)

> **Mục tiêu:** Cache-aside pattern hoạt động đúng, TTL hợp lý, invalidation không bị stale data.
> **Giải quyết vấn đề đề bài:** §4.3 External Caching

- [x] **3.1 Cache-Aside Pattern (Redis)** | Độ khó: **M** (~4h)
  - **Output:** Cache cho `GET /content/{id}` và `GET /users/{id}/profile` + response header `X-Cache: HIT|MISS`
  - **Chi tiết:**
    - `CacheService` — wrapper cho RedisTemplate với get/set/delete
    - `CacheKeyBuilder` — utility class tạo cache key (KHÔNG hardcode string)
    - Flow: Check Redis → HIT: return → MISS: query PG replica → SET Redis → return
    - Response header `X-Cache: HIT` hoặc `X-Cache: MISS`
    - Serialization: Jackson JSON (không dùng JDK serialization)
  - **Verify:** Lần 1 MISS, lần 2 HIT. Check Redis key tồn tại.

- [x] **3.2 TTL Strategy theo Data Type** | Độ khó: **S** (~2h)
  - **Output:** TTL khác nhau cho từng loại data, configurable qua `application.yml`
  - **TTL config:**

    | Data type | TTL | Lý do |
    |---|---|---|
    | Content detail | 10 phút | Thay đổi ít, read rất nhiều |
    | User profile | 3 phút | Thay đổi vừa phải |
    | Feed | 45 giây | Stale nhanh, cần fresh |
    | Metadata | 30 phút | Rất ổn định |

  - **Chi tiết:**
    - `CacheTtlConfig` class đọc từ `application.yml`
    - `CacheKeyBuilder` include data type → `CacheService` lookup TTL theo type
  - **Verify:** Redis TTL đúng cho từng key type (`TTL content:123` vs `TTL feed:page:1`)

- [x] **3.3 Cache Invalidation on Write** | Độ khó: **M** (~3h)
  - **Output:** POST/PUT → delete cache key (không update trực tiếp) + invalidate related keys
  - **Chi tiết:**
    - `POST /content` → delete `feed:*` related keys (hoặc specific page keys)
    - `PUT /users/{id}/profile` → delete `user:{id}:profile`
    - Pattern: delete-on-write (lazy repopulation on next read)
    - Xử lý edge case: delete cache TRƯỚC hay SAU write DB? → SAU (để tránh stale repopulation)
  - **Verify:** Update profile → GET profile lần sau là MISS → trả data mới

---

## Tầng 3 — Advanced Cache Problems

> **Mục tiêu:** Hệ thống chịu được extreme scenarios — hot key, stampede, concurrent update.
> **Giải quyết vấn đề đề bài:** §4.4 Hot Key, §4.5 Cache Stampede, §4.6 Cache Versioning

- [x] **4.1 Hot Key — Request Coalescing** | Độ khó: **L** (~6h)
  - **Output:** `HotKeyCoalescer` — chỉ 1 request đi DB khi cache miss, các request khác chờ CompletableFuture
  - **Chi tiết:**
    - `ConcurrentHashMap<String, CompletableFuture<T>>` — key = cache key, value = pending future
    - Request 1 miss cache → tạo future, query DB, complete future
    - Request 2..N cùng key → thấy có pending future → chờ kết quả
    - Timeout protection: future phải có timeout (VD: 5s) để không block forever
    - Cleanup: remove key khỏi map sau khi future complete
  - **Verify:** 100 concurrent requests cùng key → DB chỉ nhận 1 query (check PG log)

- [x] **4.2 Hot Key — Cache Key Fanout** | Độ khó: **M** (~3h)
  - **Output:** `KeyFanoutCache` — nhân bản hot key thành N shard để giảm tải Redis single slot
  - **Chi tiết:**
    - Hot key `content:{id}` → `content:{id}:shard:{0..N-1}` (N = 8 hoặc configurable)
    - Read: hash requestId/threadId → chọn 1 shard → read
    - Write/Invalidate: xóa TẤT CẢ N shards
    - Kết hợp với Caffeine local cache (L1 trước Redis L2)
    - Caffeine config: `maximumSize=1000, expireAfterWrite=10s`
  - **Verify:** Redis có N key cho 1 hot content. Load phân tán đều qua các shard.

- [ ] **4.3 Cache Stampede — Probabilistic Early Refresh** | Độ khó: **L** (~6h)
  - **Output:** `StampedeGuard` — refresh cache trước khi hết hạn, tránh thundering herd
  - **Chi tiết:**
    - **Implement:** Probabilistic Early Recomputation (PER algorithm)
      ```
      shouldRefresh = (currentTime - (expiry - TTL)) > TTL * (1 - beta * ln(random()))
      ```
    - Khi đọc cache: nếu shouldRefresh = true → trigger async refresh (background thread)
    - Các request khác vẫn nhận stale data (trong soft-TTL window)
    - **Phân tích trong doc** (2 chiến lược):
      1. PER (probabilistic early refresh) — implement
      2. Mutex/distributed lock — phân tích trade-off
  - **Mô phỏng stampede:** k6 script với TTL=5s, 500 concurrent users
  - **Verify:** DB QPS không spike khi TTL hết hạn (so sánh trước/sau fix)

- [ ] **4.4 Cache Versioning** | Độ khó: **M** (~4h)
  - **Output:** `VersionedCacheService` — cache key có version, bump version khi update
  - **Chi tiết:**
    - Cache key format: `user:{id}:v{version}:profile`
    - Version được lưu trong DB column `users.version` (integer, increment on update)
    - Flow update: bump version trong DB → set new versioned key → cũ tự expire theo TTL
    - **Chứng minh race condition:** demo script 2 concurrent PUT cùng user
      - Không versioning: request A write cache với data cũ AFTER request B đã write DB
      - Có versioning: mỗi request write key khác nhau → không conflict
  - **Verify:** 2 concurrent update → cache luôn có data mới nhất (version cao nhất)

---

## Tầng 4 — CDN + Deployment

> **Mục tiêu:** Hiểu CDN edge cache, set đúng headers, deploy lên K8s.
> **Giải quyết vấn đề đề bài:** §4.7 CDN & Global Reads

- [ ] **5.1 Signed URL + Cache-Control Headers** | Độ khó: **M** (~4h)
  - **Output:** `SignedUrlService` + đúng `Cache-Control` header cho từng content type
  - **Chi tiết:**
    - **Signed URL:** HMAC-SHA256 signature cho media URLs
      - Format: `/media/{id}?expires={timestamp}&signature={hmac}`
      - Verify signature ở server trước khi serve
    - **Cache-Control headers:**
      ```
      Static content:  Cache-Control: public, max-age=86400, stale-while-revalidate=3600
      API (content):   Cache-Control: public, max-age=300, stale-if-error=86400
      User-specific:   Cache-Control: private, max-age=60
      ```
    - **Document flow:** Client → CDN → Origin → Redis → PostgreSQL
    - CDN có thể mock bằng Nginx reverse proxy với `proxy_cache`
  - **Verify:** Response headers đúng. Signed URL hết hạn → 403. curl thấy đúng Cache-Control.

- [ ] **5.2 Kubernetes Deployment** | Độ khó: **M** (~4h)
  - **Output:** `k8s/deployment.yaml`, `k8s/service.yaml`, HPA config
  - **Chi tiết:**
    - Deployment: Spring Boot app với 2 replicas (min)
    - Service: LoadBalancer hoặc NodePort
    - HPA: scale 2–10 pods dựa trên CPU (target 70%)
    - Liveness probe: `/actuator/health/liveness`
    - Readiness probe: `/actuator/health/readiness`
    - ConfigMap cho `application.yml`
    - Secret cho DB password, Redis password
  - **Verify:** `kubectl apply` thành công, pods Running, service accessible

---

## Tầng 5 — Benchmark + Report

> **Mục tiêu:** Có số liệu thực tế cho mọi claim. Báo cáo đạt trọng tâm "lập luận kiến trúc".
> **Giải quyết vấn đề đề bài:** §4.8 Giới hạn Read Scaling, §5 Benchmark, §6 Deliverables

- [ ] **6.1 Load Test Scripts (k6)** | Độ khó: **M** (~4h)
  - **Output:** k6 scripts cho 5 kịch bản benchmark bắt buộc
  - **Scripts:**
    - `load-test/cold-warm-cache.js` — B1: Cold vs Warm cache
    - `load-test/hot-key-test.js` — B2: Hot key 10k req/s vào 1 ID + B3: có/không coalescing
    - `load-test/stampede-test.js` — B4: Cache stampede simulation
    - `load-test/cdn-headers-test.js` — B5: Với/không CDN layer
    - `load-test/baseline-no-cache.js` — Baseline không cache
  - **Verify:** Mỗi script chạy được, output ra summary metrics

- [ ] **6.2 Bảng Benchmark Hoàn Chỉnh** | Độ khó: **M** (~4h)
  - **Output:** `docs/bench-results.md` với bảng số liệu đầy đủ
  - **Bảng bắt buộc:**

    | Kịch bản | p50 (ms) | p95 (ms) | p99 (ms) | DB QPS | Cache Hit % | Error % |
    |---|---|---|---|---|---|---|
    | No cache (baseline) | ? | ? | ? | ? | 0% | ? |
    | Warm cache | ? | ? | ? | ? | ? | ? |
    | Hot key — no coalescing | ? | ? | ? | ? | ? | ? |
    | Hot key — with coalescing | ? | ? | ? | ? | ? | ? |
    | Cache stampede — no fix | ? | ? | ? | ? | ? | ? |
    | Cache stampede — fixed | ? | ? | ? | ? | ? | ? |

  - **Verify:** Mọi ô có số liệu thực, không có ô trống

- [ ] **6.3 Architecture Report** | Độ khó: **L** (~8h)
  - **Output:** `docs/architecture-report.md` — báo cáo kỹ thuật trọng tâm lập luận
  - **Cấu trúc bắt buộc (theo đề):**
    1. Giới thiệu bài toán & Motivation
    2. Kiến trúc tổng thể (có diagram)
    3. Read Scaling Strategy
       - 3.1 DB optimization (index, materialized view) — trả lời §4.1
       - 3.2 Read replicas — thiết kế và giới hạn — trả lời §4.2
       - 3.3 Cache layer — design decisions — trả lời §4.3
    4. Hot Key & Cache Stampede — trả lời §4.4, §4.5
       - 4.1 Phân tích vấn đề + reproduce steps
       - 4.2 Giải pháp triển khai
       - 4.3 Kết quả benchmark
    5. Cache Versioning & Consistency — trả lời §4.6
    6. CDN Layer — trả lời §4.7
    7. Khi KHÔNG nên dùng read scaling — trả lời §4.8
    8. Kết quả benchmark tổng hợp
    9. Kết luận & Lessons Learned
  - **Câu hỏi lập luận bắt buộc trong report:**
    - Vì sao với read-heavy, tối ưu DB phải là bước đầu tiên?
    - Khi nào read replica không còn đủ?
    - Cache giải quyết vấn đề gì mà replica không giải quyết được?
    - Vì sao hot key "phá vỡ giả định" của cache thông thường?
    - So sánh trade-off 2 chiến lược stampede
    - So sánh cache key versioning với write-through cache
    - CDN edge cache khác application cache về bản chất thế nào?
  - **Verify:** Mỗi section có lập luận + số liệu, không chỉ mô tả code

---

## Tóm tắt tổng quan

| Tầng | Số task | Tổng estimate | Phụ thuộc |
|---|---|---|---|
| **0 — Infrastructure** | 3 task (1.1, 1.2, 1.3) | ~7h | Không |
| **1 — Core API** | 3 task (2.1, 2.2, 2.3) | ~11h | Tầng 0 |
| **2 — Cache Core** | 3 task (3.1, 3.2, 3.3) | ~9h | Tầng 1 |
| **3 — Advanced Cache** | 4 task (4.1, 4.2, 4.3, 4.4) | ~19h | Tầng 2 |
| **4 — CDN + K8s** | 2 task (5.1, 5.2) | ~8h | Tầng 3 |
| **5 — Benchmark + Report** | 3 task (6.1, 6.2, 6.3) | ~16h | Tầng 4 |
| **Tổng** | **18 task** | **~70h** | — |

---

## Thứ tự thực hiện khuyến nghị

```
@tech 1.1  →  @tech 1.2  →  @tech 1.3       ← Tầng 0: Infrastructure
     ↓
@tech 2.1  →  @tech 2.2  →  @tech 2.3       ← Tầng 1: Core API
     ↓
@tech 3.1  →  @tech 3.2  →  @tech 3.3       ← Tầng 2: Cache Core
     ↓
@bench 6.1 (B1: cold vs warm cache)          ← Benchmark sau cache cơ bản
     ↓
@tech 4.1  →  @tech 4.2                      ← Tầng 3a: Hot Key
     ↓
@bench 6.2 (B2, B3: hot key)                 ← Benchmark hot key
     ↓
@tech 4.3                                    ← Tầng 3b: Stampede
     ↓
@bench 6.2 (B4: stampede)                    ← Benchmark stampede
     ↓
@tech 4.4                                    ← Tầng 3c: Versioning
     ↓
@tech 5.1  →  @tech 5.2                      ← Tầng 4: CDN + K8s
     ↓
@bench 6.1 (B5: CDN)                         ← Benchmark CDN
     ↓
@bench 6.2                                   ← Bảng benchmark hoàn chỉnh
     ↓
@tech 6.3                                    ← Architecture Report
```

---

## Mapping sang Timeline đề bài (12 tuần)

| Tuần | Task | Milestone |
|---|---|---|
| 1 | 1.1, 1.2, 1.3 | Docker Compose chạy, schema + seed, Spring Boot scaffold |
| 2–3 | 2.1, 2.2, 2.3 | CRUD API, materialized view, read replica routing |
| 4 | 3.1, 3.2, 3.3 | Cache-aside Redis, TTL strategy, invalidation |
| 5 | Benchmark B1 + Review | Cold/warm cache benchmark, review kiến trúc |
| 6 | 4.1, 4.2 | Hot key coalescing + fanout |
| 7 | Benchmark B2-B3 + 4.3 | Hot key benchmark + cache stampede fix |
| 8 | Benchmark B4 + 4.4 | Stampede benchmark + cache versioning |
| 9 | 5.1 | Signed URL + Cache-Control headers |
| 10 | 5.2 + Benchmark B5 | K8s deployment + CDN benchmark |
| 11 | 6.1, 6.2 | Load test scripts hoàn chỉnh + bảng benchmark |
| 12 | 6.3 + Demo | Architecture report + video demo |
