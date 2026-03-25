# Hướng dẫn Chạy và Test Dự Án — Dành cho Giảng viên

> Tài liệu hướng dẫn chi tiết cách khởi chạy toàn bộ hệ thống và test từng tính năng
> của Read-Heavy Content Delivery Platform.

---

## Mục lục

1. [Yêu cầu hệ thống](#1-yêu-cầu-hệ-thống)
2. [Khởi chạy dự án](#2-khởi-chạy-dự-án)
3. [Truy cập Swagger UI](#3-truy-cập-swagger-ui)
4. [Test Case chi tiết](#4-test-case-chi-tiết)
   - 4.1 [CRUD Content](#41-crud-content)
   - 4.2 [Feed — Cursor-based Pagination](#42-feed--cursor-based-pagination)
   - 4.3 [User Profile — CRUD + Cache Versioning](#43-user-profile--crud--cache-versioning)
   - 4.4 [Cache-Aside — HIT/MISS](#44-cache-aside--hitmiss)
   - 4.5 [Cache Invalidation on Write](#45-cache-invalidation-on-write)
   - 4.6 [Hot Key — Request Coalescing + Fanout](#46-hot-key--request-coalescing--fanout)
   - 4.7 [Cache Stampede — Probabilistic Early Refresh](#47-cache-stampede--probabilistic-early-refresh)
   - 4.8 [Cache Versioning — Race Condition Proof](#48-cache-versioning--race-condition-proof)
   - 4.9 [Signed URL](#49-signed-url)
   - 4.10 [Cache-Control Headers](#410-cache-control-headers)
   - 4.11 [Read Replica Routing](#411-read-replica-routing)
5. [Chạy Benchmark (k6)](#5-chạy-benchmark-k6)
6. [Kiểm tra Kubernetes Manifests](#6-kiểm-tra-kubernetes-manifests)
7. [Dừng hệ thống](#7-dừng-hệ-thống)

---

## 1. Yêu cầu hệ thống

| Phần mềm | Phiên bản tối thiểu | Kiểm tra |
|---|---|---|
| **Docker Desktop** | 4.x | `docker --version` |
| **Docker Compose** | 2.x | `docker compose version` |
| **k6** (optional, cho benchmark) | Latest | `k6 version` |
| **curl** (hoặc Postman) | Any | `curl --version` |

> **Lưu ý:** Không cần cài Java, Maven, PostgreSQL, Redis — tất cả chạy trong Docker.

---

## 2. Khởi chạy dự án

### Bước 1 — Clone và chạy Docker Compose

```bash
cd source/content-platform

# Build và khởi chạy toàn bộ stack (lần đầu ~3-5 phút)
docker compose up --build -d
```

### Bước 2 — Kiểm tra tất cả services đang chạy

```bash
docker compose ps
```

**Expected output — 4 services Running:**

| Service | Port | Vai trò |
|---|---|---|
| `pg-leader` | 5432 | PostgreSQL primary (R/W) |
| `pg-follower` | 5433 | PostgreSQL replica (R/O) |
| `redis` | 6379 | Redis cache |
| `app` | 8080 | Spring Boot application |

### Bước 3 — Verify health check

```bash
curl http://localhost:8080/actuator/health
```

**Expected:** `{"status":"UP"}` — app đã kết nối DB + Redis thành công.

### Bước 4 — Verify seed data

```bash
# Kiểm tra số lượng content (expect: 100,000)
curl -s http://localhost:8080/api/v1/feed | jq '.items | length'

# Kiểm tra 1 content cụ thể
curl -s http://localhost:8080/api/v1/content/1 | jq .
```

---

## 3. Truy cập Swagger UI

Mở trình duyệt:

```
http://localhost:8080/swagger-ui.html
```

Swagger UI cho phép:
- Xem tất cả endpoints + request/response schema
- **Test interactive** — gọi API trực tiếp từ browser
- Xem response headers (X-Cache, Cache-Control, ETag)

> **OpenAPI JSON**: http://localhost:8080/v3/api-docs

---

## 4. Test Case chi tiết

### 4.1 CRUD Content

#### TC-01: Đọc content by ID

```bash
curl -i http://localhost:8080/api/v1/content/1
```

**Kiểm tra:**
- [x] Status: `200 OK`
- [x] Body chứa: `id`, `title`, `body`, `summary`, `authorId`, `authorName`
- [x] Header `X-Cache`: `MISS` (lần đầu) hoặc `HIT` (lần sau)
- [x] Header `Cache-Control`: `public, max-age=300, s-maxage=600, ...`
- [x] Header `ETag`: có giá trị

#### TC-02: Đọc content không tồn tại

```bash
curl -i http://localhost:8080/api/v1/content/999999
```

**Kiểm tra:**
- [x] Status: `404 Not Found`
- [x] Body chứa error message

#### TC-03: Tạo content mới

```bash
curl -i -X POST http://localhost:8080/api/v1/content \
  -H "Content-Type: application/json" \
  -d '{
    "title": "Test Content from Tester",
    "body": "This is a test content body created during testing.",
    "summary": "Test summary",
    "authorId": 1
  }'
```

**Kiểm tra:**
- [x] Status: `201 Created`
- [x] Body chứa content mới với `id` tự tăng
- [x] Header `Cache-Control`: `no-store`

#### TC-04: Tạo content với dữ liệu không hợp lệ

```bash
curl -i -X POST http://localhost:8080/api/v1/content \
  -H "Content-Type: application/json" \
  -d '{"title": "", "body": "", "authorId": null}'
```

**Kiểm tra:**
- [x] Status: `400 Bad Request`
- [x] Body chứa validation errors

---

### 4.2 Feed — Cursor-based Pagination

#### TC-05: Feed trang đầu

```bash
curl -i http://localhost:8080/api/v1/feed
```

**Kiểm tra:**
- [x] Status: `200 OK`
- [x] Body: `items` (array, default 20 items), `nextCursor`, `hasMore: true`
- [x] Header `Cache-Control`: `public, max-age=30, s-maxage=45, ...`

#### TC-06: Feed trang 2 (dùng cursor)

```bash
# Lấy nextCursor từ TC-05
CURSOR="<nextCursor từ response trước>"
curl -i "http://localhost:8080/api/v1/feed?cursor=$CURSOR"
```

**Kiểm tra:**
- [x] Status: `200 OK`
- [x] Items khác với trang 1
- [x] `nextCursor` mới cho trang tiếp

#### TC-07: Feed với custom size

```bash
curl -i "http://localhost:8080/api/v1/feed?size=5"
```

**Kiểm tra:**
- [x] `items` có đúng 5 items

---

### 4.3 User Profile — CRUD + Cache Versioning

#### TC-08: Đọc user profile

```bash
curl -i http://localhost:8080/api/v1/users/1/profile
```

**Kiểm tra:**
- [x] Status: `200 OK`
- [x] Body: `id`, `username`, `displayName`, `bio`, `avatarUrl`, `version`, `createdAt`
- [x] Header `Cache-Control`: `private, max-age=60, ...`
- [x] Header `ETag`: chứa `user-1-v{version}`
- [x] Header `X-Cache`: `MISS` (lần đầu), `HIT` (lần sau)

#### TC-09: Update user profile

```bash
curl -i -X PUT http://localhost:8080/api/v1/users/1/profile \
  -H "Content-Type: application/json" \
  -d '{"displayName": "Updated Name by Tester"}'
```

**Kiểm tra:**
- [x] Status: `200 OK`
- [x] `displayName` đã thay đổi
- [x] `version` tăng lên (ví dụ: 1 → 2)
- [x] Header `Cache-Control`: `no-store`

#### TC-10: Đọc lại sau update — verify cache versioning

```bash
# Đọc lại ngay sau update
curl -i http://localhost:8080/api/v1/users/1/profile
```

**Kiểm tra:**
- [x] `displayName`: `"Updated Name by Tester"` (data mới)
- [x] `version`: version mới (vd: 2)
- [x] `ETag`: chứa version mới (`user-1-v2`)
- [x] `X-Cache`: có thể `HIT` (proactive populate trong update path)

---

### 4.4 Cache-Aside — HIT/MISS

#### TC-11: Verify cache MISS → HIT flow

```bash
# Bước 1: Flush Redis (xóa tất cả cache)
docker exec redis redis-cli FLUSHALL

# Bước 2: Request lần 1 → MISS (query DB, populate cache)
curl -i http://localhost:8080/api/v1/content/42
# Kiểm tra: X-Cache: MISS

# Bước 3: Request lần 2 → HIT (từ Redis)
curl -i http://localhost:8080/api/v1/content/42
# Kiểm tra: X-Cache: HIT
```

**Kiểm tra:**
- [x] Lần 1: `X-Cache: MISS`
- [x] Lần 2: `X-Cache: HIT`
- [x] Cả 2 lần body giống nhau

#### TC-12: Verify Redis có key

```bash
# Xem tất cả cache keys trong Redis
docker exec redis redis-cli KEYS "*"

# Xem TTL của 1 key cụ thể
docker exec redis redis-cli TTL "content:42:shard:0"
```

**Kiểm tra:**
- [x] Có key `content:42:shard:*` (8 shards — task 4.2)
- [x] TTL > 0 (khoảng 600s cho content detail)

---

### 4.5 Cache Invalidation on Write

#### TC-13: Tạo content mới → feed cache bị xóa

```bash
# Bước 1: Load feed để populate cache
curl -s http://localhost:8080/api/v1/feed > /dev/null

# Bước 2: Kiểm tra có feed cache keys
docker exec redis redis-cli KEYS "feed:*"

# Bước 3: Tạo content mới → trigger cascade invalidation
curl -X POST http://localhost:8080/api/v1/content \
  -H "Content-Type: application/json" \
  -d '{"title":"Invalidation Test","body":"Testing cache invalidation","summary":"test","authorId":1}'

# Bước 4: Kiểm tra feed cache đã bị xóa
docker exec redis redis-cli KEYS "feed:*"
```

**Kiểm tra:**
- [x] Bước 2: có feed cache keys
- [x] Bước 4: feed cache keys đã bị xóa (hoặc ít hơn)

---

### 4.6 Hot Key — Request Coalescing + Fanout

#### TC-14: Verify key fanout (8 shards)

```bash
# Flush cache trước
docker exec redis redis-cli FLUSHALL

# Request 1 content → tạo 8 shard keys
curl -s http://localhost:8080/api/v1/content/1 > /dev/null

# Kiểm tra 8 shard keys
docker exec redis redis-cli KEYS "content:1:shard:*"
```

**Kiểm tra:**
- [x] Có đúng 8 keys: `content:1:shard:0` đến `content:1:shard:7`

#### TC-15: Stress test hot key (nếu có k6)

```bash
k6 run --env HOT_KEY_ID=1 --env SCENARIO=with_fix load-test/hot-key-test.js
```

**Kiểm tra:**
- [x] Cache Hit Rate cao (>95%)
- [x] Error rate < 5%
- [x] p95 latency hợp lý

---

### 4.7 Cache Stampede — Probabilistic Early Refresh

#### TC-16: Verify StampedeGuard log

```bash
# Flush cache
docker exec redis redis-cli FLUSHALL

# Request để populate cache
curl -s http://localhost:8080/api/v1/content/42 > /dev/null

# Đợi gần hết TTL (80% of 600s ≈ sau 480s) — hoặc set TTL ngắn cho test
# Xem logs cho StampedeGuard trigger
docker compose logs app --tail=50 | grep -i "stampede"
```

**Kiểm tra:**
- [x] Log `StampedeGuard: triggering early refresh for 'content:42:shard:0'` xuất hiện khi gần hết TTL

> **Tip cho test nhanh:** Tạm đổi TTL trong `application.yml` sang giá trị nhỏ (1 phút) để StampedeGuard trigger sớm hơn.

---

### 4.8 Cache Versioning — Race Condition Proof

#### TC-17: Chứng minh versioned cache key

```bash
# Bước 1: Đọc user profile → tạo versioned cache key
curl -s http://localhost:8080/api/v1/users/5/profile | jq .version
# Giả sử version = 1

# Bước 2: Kiểm tra Redis — key có version
docker exec redis redis-cli KEYS "user:5:*"
# Expected: user:5:v1:profile

# Bước 3: Update profile → version tăng
curl -X PUT http://localhost:8080/api/v1/users/5/profile \
  -H "Content-Type: application/json" \
  -d '{"displayName": "Versioned Test"}'

# Bước 4: Kiểm tra Redis — key mới với version mới
docker exec redis redis-cli KEYS "user:5:*"
# Expected: user:5:v1:profile (orphaned, tự expire) + user:5:v2:profile (new)
```

**Kiểm tra:**
- [x] Trước update: key `user:5:v1:profile` tồn tại
- [x] Sau update: key `user:5:v2:profile` tồn tại (proactive populate)
- [x] Key v1 sẽ tự expire sau TTL 3 phút

#### TC-18: Concurrent update — no stale data

```bash
# 2 concurrent PUT (chạy trong 2 terminal cùng lúc)
# Terminal 1:
curl -X PUT http://localhost:8080/api/v1/users/10/profile \
  -H "Content-Type: application/json" \
  -d '{"displayName": "Update A"}'

# Terminal 2 (chạy NGAY sau terminal 1):
curl -X PUT http://localhost:8080/api/v1/users/10/profile \
  -H "Content-Type: application/json" \
  -d '{"displayName": "Update B"}'

# Verify: đọc profile → phải là data mới nhất
curl -s http://localhost:8080/api/v1/users/10/profile | jq '{displayName, version}'
```

**Kiểm tra:**
- [x] `displayName` là giá trị của update cuối cùng (B)
- [x] `version` là version cao nhất
- [x] Không có stale data (nhờ versioned key)

---

### 4.9 Signed URL

#### TC-19: Tạo signed URL

```bash
curl -i -X POST http://localhost:8080/api/v1/content/42/sign
```

**Kiểm tra:**
- [x] Status: `200 OK`
- [x] Body: `signedUrl` (format: `/api/v1/content/42?expires=...&sig=...`)
- [x] Body: `expiresAt` (ISO-8601 timestamp, ~1 giờ từ bây giờ)
- [x] Header `Cache-Control`: `no-store`

#### TC-20: Verify signed URL structure

```bash
# Lấy signedUrl từ TC-19
SIGNED_URL=$(curl -s -X POST http://localhost:8080/api/v1/content/42/sign | jq -r '.signedUrl')
echo $SIGNED_URL
# Expected: /api/v1/content/42?expires=1711360000&sig=a1b2c3d4...
```

**Kiểm tra:**
- [x] URL chứa `expires` parameter (Unix timestamp)
- [x] URL chứa `sig` parameter (hex string, ~64 chars)

---

### 4.10 Cache-Control Headers

#### TC-21: Verify headers per endpoint

```bash
# Content detail — public, CDN cache
curl -sI http://localhost:8080/api/v1/content/1 | grep -iE "cache-control|etag|x-cache"

# Metadata — public, long cache
curl -sI http://localhost:8080/api/v1/content/1/metadata | grep -iE "cache-control|x-cache"

# User profile — private, browser only
curl -sI http://localhost:8080/api/v1/users/1/profile | grep -iE "cache-control|etag|x-cache"

# Feed — public, short cache
curl -sI http://localhost:8080/api/v1/feed | grep -iE "cache-control|x-cache"
```

**Expected headers:**

| Endpoint | Cache-Control | ETag |
|---|---|---|
| `/content/{id}` | `public, max-age=300, s-maxage=600, stale-while-revalidate=3600, stale-if-error=86400` | `"content-{id}"` |
| `/content/{id}/metadata` | `public, max-age=1800, s-maxage=3600, stale-while-revalidate=3600` | — |
| `/users/{id}/profile` | `private, max-age=60, stale-while-revalidate=120` | `"user-{id}-v{version}"` |
| `/feed` | `public, max-age=30, s-maxage=45, stale-while-revalidate=60` | — |

---

### 4.11 Read Replica Routing

#### TC-22: Verify read → follower, write → leader

```bash
# Xem logs để verify routing
docker compose logs app --tail=100 | grep -iE "leader|follower|routing"
```

Hoặc kiểm tra qua PostgreSQL:

```bash
# Kiểm tra active connections trên leader
docker exec pg-leader psql -U app_user -d content_platform \
  -c "SELECT count(*) FROM pg_stat_activity WHERE usename='app_user';"

# Kiểm tra active connections trên follower
docker exec pg-follower psql -U app_user -d content_platform \
  -c "SELECT count(*) FROM pg_stat_activity WHERE usename='app_user';"
```

**Kiểm tra:**
- [x] Cả leader và follower đều có connections
- [x] Read operations (GET) được route tới follower
- [x] Write operations (POST/PUT) được route tới leader

---

## 5. Chạy Benchmark (k6)

> Yêu cầu: cài k6 (https://k6.io/docs/getting-started/installation/)

### B1 — Cold vs Warm Cache

```bash
# Cold cache
docker exec redis redis-cli FLUSHALL
k6 run --env PHASE=cold load-test/cold-warm-cache.js

# Warm cache (chạy ngay sau cold)
k6 run --env PHASE=warm load-test/cold-warm-cache.js
```

### Baseline — No Cache

```bash
docker exec redis redis-cli FLUSHALL
k6 run load-test/baseline-no-cache.js
```

### B2 + B3 — Hot Key

```bash
# Without protection
k6 run --env SCENARIO=no_fix load-test/hot-key-test.js

# With coalescing + fanout
k6 run --env SCENARIO=with_fix load-test/hot-key-test.js
```

### B4 + B5 — Cache Stampede

```bash
# Without StampedeGuard
k6 run --env SCENARIO=no_fix load-test/stampede-test.js

# With PER fix
k6 run --env SCENARIO=with_fix load-test/stampede-test.js
```

### B6 — CDN Headers

```bash
k6 run load-test/cdn-headers-test.js
```

> **Kết quả benchmark:** Điền vào `docs/bench-results.md`

---

## 6. Kiểm tra Kubernetes Manifests

K8s manifests nằm trong `source/content-platform/k8s/`. Kiểm tra cú pháp:

```bash
# Validate tất cả manifests (cần kubectl)
kubectl apply --dry-run=client -f source/content-platform/k8s/

# Hoặc xem từng file
cat source/content-platform/k8s/deployment.yaml
cat source/content-platform/k8s/hpa.yaml
```

**Checklist K8s:**
- [x] `namespace.yaml`: namespace `content-platform`
- [x] `configmap.yaml`: non-sensitive config (TTL, ports, actuator)
- [x] `secret.yaml`: DB/Redis passwords (base64)
- [x] `deployment.yaml`: 2 replicas, 3 probes (startup/liveness/readiness), resource limits
- [x] `service.yaml`: NodePort:30080
- [x] `hpa.yaml`: auto-scale 2-10 pods, CPU target 70%

---

## 7. Dừng hệ thống

```bash
cd source/content-platform

# Dừng tất cả containers
docker compose down

# Dừng + xóa volumes (reset DB data)
docker compose down -v
```

---

## Tóm tắt Test Cases

| # | Test Case | Tính năng kiểm tra | Lệnh chính |
|---|---|---|---|
| TC-01 | Đọc content | CRUD + cache | `GET /content/1` |
| TC-02 | Content 404 | Error handling | `GET /content/999999` |
| TC-03 | Tạo content | CRUD + validation | `POST /content` |
| TC-04 | Validation error | Bean validation | `POST /content` (invalid) |
| TC-05 | Feed trang 1 | Pagination + MView | `GET /feed` |
| TC-06 | Feed trang 2 | Cursor pagination | `GET /feed?cursor=...` |
| TC-07 | Feed custom size | Pagination | `GET /feed?size=5` |
| TC-08 | User profile | Cache-aside + versioning | `GET /users/1/profile` |
| TC-09 | Update profile | Write + version bump | `PUT /users/1/profile` |
| TC-10 | Read after update | Cache versioning verify | `GET /users/1/profile` |
| TC-11 | Cache MISS→HIT | Cache-aside flow | Flush + 2× GET |
| TC-12 | Redis keys | Key fanout verify | `KEYS "*"` |
| TC-13 | Cache invalidation | Cascade delete | POST + KEYS feed:* |
| TC-14 | Key fanout 8 shards | Hot key protection | `KEYS content:1:shard:*` |
| TC-15 | Hot key stress | Coalescing + fanout | k6 hot-key-test.js |
| TC-16 | Stampede guard | PER algorithm | Logs grep stampede |
| TC-17 | Versioned key | Cache versioning | `KEYS user:5:*` |
| TC-18 | Concurrent update | Race condition proof | 2× PUT same user |
| TC-19 | Signed URL | HMAC-SHA256 | `POST /content/42/sign` |
| TC-20 | Signed URL structure | URL format | Verify params |
| TC-21 | Cache-Control headers | CDN headers | `curl -I` per endpoint |
| TC-22 | Read replica routing | Leader/follower split | pg_stat_activity |
