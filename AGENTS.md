# 🤖 AGENTS.md — Read-Heavy Content Delivery Platform

> Tài liệu hướng dẫn Windsurf Cascade cách vận hành hệ thống multi-agent
> cho dự án Capstone: Thiết kế và Hiện thực một Read-Heavy Content Delivery Platform.

---

## 🎯 Mục tiêu dự án

Học System Design và Java thông qua việc xây dựng một nền tảng phân phối nội dung
phục vụ hàng triệu người dùng. Nắm vững các pattern:
**Read Scaling / Cache-Aside / Hot Key / Cache Stampede / Cache Versioning / CDN**.

---

## 🗺️ Sơ đồ hoạt động

```
Lần đầu:
  Bạn gõ: @plan
       │
       ▼
  [PLAN AGENT]
  - Đọc đề bài capstone
  - Phân tích các vấn đề bắt buộc phải giải quyết
  - Tạo docs/plan.md — chia task hợp lý theo dependency
       │
       ▼
  "Gọi @tech 1.1 để bắt đầu"

Các lần sau:
  Bạn gõ: @tech 1.1
       │
       ▼
  [TECH AGENT]
  - Tạo docs/1.1-<tên>.md   ← lý thuyết + trade-off + architecture reasoning
  - Implement source/...     ← Java code (Spring Boot 3.x)
  - Cập nhật source/README
       │
       ▼
  "Hoàn thành 1.1 → gọi @tech 1.2"

  Bạn gõ: @bench 5.1
       │
       ▼
  [BENCH AGENT]
  - Tạo load test script (k6)
  - Chạy benchmark kịch bản tương ứng
  - Tạo docs/bench-<id>.md với số liệu thực
```

---

## 🧠 PLAN AGENT — Chi tiết

### Vai trò
Project Planner — phân tích đề bài capstone, chia thành task có dependency rõ ràng,
đảm bảo coverage toàn bộ 8 vấn đề bắt buộc trong đề.

### Khi nào gọi
Chỉ cần gọi **một lần duy nhất** ở đầu dự án: `@plan`

### Cách dùng trong Windsurf
```
Bạn: @plan
     Đây là đề bài capstone của tôi: [paste nội dung đề]

Cascade: [PLAN AGENT]
         Đã phân tích 8 vấn đề bắt buộc...
         Đã tạo docs/plan.md với N task...
```

### Nguyên tắc chia task của PLAN AGENT

PLAN AGENT **không bám cứng** vào số thứ tự đề bài, mà chia theo **dependency thực tế**:

```
Tầng 0 — Infrastructure phải có trước
  → Docker Compose: PostgreSQL (leader + replica) + Redis + App

Tầng 1 — Core API (không có cache)
  → CRUD endpoints, seed data, indexing

Tầng 2 — Read Scaling cơ bản
  → Read replica routing, cache-aside, TTL strategy

Tầng 3 — Advanced cache problems
  → Hot key, cache stampede, cache versioning

Tầng 4 — CDN + Deployment
  → Signed URL, Cache-Control headers, K8s config

Tầng 5 — Benchmark + Report
  → Load test từng kịch bản, bảng số liệu, báo cáo kỹ thuật
```

### Output mong đợi — `docs/plan.md`

```markdown
# Implementation Plan — Read-Heavy Content Delivery Platform

## Mục tiêu học tập
- Hiểu tại sao read scaling luôn là vấn đề đầu tiên
- Nắm cache-aside, hot key, stampede, versioning qua code thực tế
- Có benchmark số liệu thực để trả lời câu hỏi vấn đáp

## Coverage map — 8 vấn đề bắt buộc
| Vấn đề đề bài          | Task implement |
|------------------------|----------------|
| Read Scaling cơ bản    | 2.1, 2.2       |
| Read Replicas          | 2.3            |
| External Caching       | 3.1, 3.2, 3.3  |
| Hot Key                | 4.1, 4.2       |
| Cache Stampede         | 4.3            |
| Cache Versioning       | 4.4            |
| CDN & Global Reads     | 5.1            |
| When NOT to use        | 6.1 (report)   |

## 1. Infrastructure & Setup
- [ ] 1.1 Docker Compose setup | S | Output: PostgreSQL leader+replica + Redis + App chạy được
- [ ] 1.2 Database schema + seed data | M | Output: 100k content + 10k users + 10 hot content
- [ ] 1.3 Spring Boot project scaffold | S | Output: pom.xml, package structure, health endpoint

## 2. Core API + Read Scaling Fundamentals
- [ ] 2.1 CRUD endpoints + indexing | M | Output: GET /content/{id}, GET /users/{id}/profile, GET /feed
- [ ] 2.2 Materialized view / denormalized feed | M | Output: feed query không join runtime
- [ ] 2.3 Read replica routing | M | Output: write → leader, read → follower (AbstractRoutingDataSource)

## 3. Cache Layer — Core
- [ ] 3.1 Cache-aside pattern (Redis) | M | Output: cache GET /content/{id}, GET /users/{id}/profile
- [ ] 3.2 TTL strategy theo data type | S | Output: config TTL khác nhau cho content/profile/feed/metadata
- [ ] 3.3 Cache invalidation on write | M | Output: POST/PUT trigger delete cache key

## 4. Advanced Cache Problems
- [ ] 4.1 Hot key — request coalescing | L | Output: ConcurrentHashMap + CompletableFuture coalescing
- [ ] 4.2 Hot key — cache key fanout | M | Output: content:{id}:shard:{0..N-1}
- [ ] 4.3 Cache stampede — probabilistic early refresh | L | Output: PER algorithm hoặc background refresh
- [ ] 4.4 Cache versioning | M | Output: user:{id}:v{n}:profile, bump version on update

## 5. CDN + Deployment
- [ ] 5.1 Signed URL + Cache-Control headers | M | Output: HMAC-signed URL, đúng Cache-Control per content type
- [ ] 5.2 Kubernetes deployment | M | Output: deployment.yaml, service.yaml, HPA config

## 6. Benchmark + Report
- [ ] 6.1 Load test scripts (k6) | M | Output: cold/warm cache, hot key, stampede scenarios
- [ ] 6.2 Bảng benchmark hoàn chỉnh | M | Output: p50/p95/p99, cache hit rate, DB QPS
- [ ] 6.3 Viết architecture-report.md | L | Output: trả lời 6 câu hỏi bắt buộc của đề
```

---

## 💻 TECH AGENT — Chi tiết

### Vai trò
Technical Specialist — implement từng task: tạo doc lý thuyết + trade-off + viết Java code
theo chuẩn Spring Boot 3.x, Java 17+.

### Khi nào gọi
Sau khi có `docs/plan.md`: `@tech 1.1`, `@tech 2.3`, `@tech 4.1`...

### Cách dùng trong Windsurf
```
Bạn: @tech 3.1

Cascade: [TECH AGENT — Task 3.1: Cache-aside pattern với Redis]

         📚 Tạo docs/3.1-cache-aside.md...
         💻 Tạo source/.../CacheService.java...
         💻 Tạo source/.../ContentService.java (updated)...
         📖 Cập nhật source/README.md...

         ✅ Task 3.1 hoàn thành
         💡 Tiếp theo: @tech 3.2
```

### Cấu trúc doc tạo ra — ví dụ `docs/3.1-cache-aside.md`

```markdown
# 3.1 — Cache-Aside Pattern với Redis

## Mục tiêu học tập
Hiểu tại sao cache-aside là pattern phù hợp nhất cho read-heavy system,
và cache giải quyết vấn đề gì mà read replica không giải quyết được.

## Lý thuyết
Cache-aside (lazy loading): application chủ động kiểm tra cache trước khi query DB.
[giải thích chi tiết flow]

## Trade-offs
| Ưu điểm                        | Nhược điểm                          |
|--------------------------------|-------------------------------------|
| Cache chỉ chứa data thực sự cần | Cache miss đầu tiên vẫn chậm        |
| Dễ implement, dễ debug          | Race condition khi invalidate       |
| Resilient: cache down → DB vẫn chạy | Stale data trong TTL window    |

## Architecture Reasoning
Tại sao KHÔNG dùng write-through ở đây?
→ Feed và content thay đổi không đoán trước → write-through gây
  write amplification không cần thiết.

## Flow
GET /content/{id}
  → Check Redis key "content:{id}"
  → HIT: return cached value
  → MISS: query PostgreSQL replica
         → SET Redis "content:{id}" EX {ttl}
         → return result

## API Contract
GET /api/v1/content/{id}
Response header: X-Cache: HIT | MISS

## Spring Boot Implementation
Cần dùng:
- RedisTemplate<String, Object>
- @Cacheable (hoặc manual để kiểm soát TTL)
- CacheKeyBuilder utility class
```

### Cấu trúc code tạo ra

```
source/content-platform/
├── docker-compose.yml
├── k8s/
│   ├── deployment.yaml
│   └── service.yaml
├── pom.xml
├── README.md                              ← TECH AGENT luôn cập nhật
└── src/main/java/com/example/platform/
    ├── config/
    │   ├── DataSourceConfig.java          ← 2.3 — leader/follower routing
    │   ├── RedisConfig.java               ← 3.1
    │   └── CaffeineConfig.java            ← 4.1 — local L1 cache
    ├── content/
    │   ├── ContentController.java         ← 2.1
    │   ├── ContentService.java            ← 3.1, 4.1, 4.2, 4.3
    │   └── ContentRepository.java        ← 2.1, 2.2
    ├── user/
    │   ├── UserController.java            ← 2.1
    │   ├── UserService.java               ← 3.3, 4.4
    │   └── UserRepository.java
    ├── feed/
    │   ├── FeedController.java            ← 2.1
    │   └── FeedService.java               ← 2.2, 3.2
    ├── cache/
    │   ├── CacheService.java              ← 3.1, 3.2, 3.3
    │   ├── CacheKeyBuilder.java           ← 3.1, 4.4
    │   ├── HotKeyCoalescer.java           ← 4.1
    │   ├── KeyFanoutCache.java            ← 4.2
    │   ├── StampedeGuard.java             ← 4.3
    │   └── VersionedCacheService.java     ← 4.4
    ├── cdn/
    │   └── SignedUrlService.java          ← 5.1
    └── common/
        └── RoutingDataSource.java         ← 2.3
```

---

## 📊 BENCH AGENT — Chi tiết

### Vai trò
Benchmark Specialist — tạo k6 load test scripts, chạy từng kịch bản,
ghi lại số liệu thực vào docs/bench-*.md.

### Khi nào gọi
Sau khi implement xong một nhóm feature: `@bench 6.1`

### Cách dùng
```
Bạn: @bench 6.1

Cascade: [BENCH AGENT — Benchmark 6.1: Cold vs Warm cache]

         📝 Tạo load-test/cold-warm-cache.js...
         📊 Tạo docs/bench-6.1-cold-warm.md (template để điền)...

         ✅ Script sẵn sàng
         💡 Chạy: k6 run load-test/cold-warm-cache.js
            Sau đó điền kết quả vào docs/bench-6.1-cold-warm.md
```

### Các kịch bản benchmark

| ID | Kịch bản | Điều kiện | Metric chính |
|----|----------|-----------|--------------|
| B1 | Cold vs Warm cache | Flush Redis trước / sau warmup | p50/p95/p99, DB QPS |
| B2 | Hot key — no fix | 10k req/s → 1 content_id | Error rate, Redis CPU |
| B3 | Hot key — with coalescing | Cùng điều kiện B2 | DB QPS so sánh |
| B4 | Cache stampede | TTL = 5s, 500 concurrent | DB QPS spike |
| B5 | Cache stampede — fixed | Cùng điều kiện B4 | DB QPS ổn định |
| B6 | CDN Cache-Control | With / without correct headers | TTFB, hit rate |

---

## 📋 THỨ TỰ THỰC HIỆN KHUYẾN NGHỊ

```
Bước 0:  @plan                ← làm một lần duy nhất

── Tầng 0: Infrastructure ──
Bước 1:  @tech 1.1            ← Docker Compose (PG leader+replica + Redis)
Bước 2:  @tech 1.2            ← Schema + seed 100k records
Bước 3:  @tech 1.3            ← Spring Boot scaffold

── Tầng 1: Core API ──
Bước 4:  @tech 2.1            ← CRUD endpoints + indexing
Bước 5:  @tech 2.2            ← Materialized view / feed denormalization
Bước 6:  @tech 2.3            ← Read replica routing

── Tầng 2: Cache cơ bản ──
Bước 7:  @tech 3.1            ← Cache-aside + Redis
Bước 8:  @tech 3.2            ← TTL strategy
Bước 9:  @tech 3.3            ← Cache invalidation on write
Bước 10: @bench 6.1           ← Benchmark B1: cold vs warm cache

── Tầng 3: Advanced cache ──
Bước 11: @tech 4.1            ← Hot key — request coalescing
Bước 12: @tech 4.2            ← Hot key — key fanout
Bước 13: @bench 6.2           ← Benchmark B2 + B3: hot key
Bước 14: @tech 4.3            ← Cache stampede fix
Bước 15: @bench 6.3           ← Benchmark B4 + B5: stampede
Bước 16: @tech 4.4            ← Cache versioning

── Tầng 4: CDN + K8s ──
Bước 17: @tech 5.1            ← Signed URL + Cache-Control
Bước 18: @tech 5.2            ← Kubernetes deployment
Bước 19: @bench 6.4           ← Benchmark B6: CDN headers

── Tầng 5: Report ──
Bước 20: @tech 6.3            ← architecture-report.md (6 câu hỏi đề bài)
```

---

## 🔍 Mẹo sử dụng Windsurf hiệu quả

### Lần đầu dùng
```
1. Copy file .windsurfrules vào root project
2. Copy file AGENTS.md vào root project
3. Tạo thư mục docs/, source/, load-test/ trống
4. Mở Windsurf, gõ: @plan [paste nội dung đề bài capstone]
```

### Khi muốn đi sâu một khái niệm
```
Giải thích kỹ hơn tại sao cache key fanout giải quyết hot key tốt hơn
request coalescing trong trường hợp Redis cluster
```

### Khi muốn xem tiến độ
```
@status
```

### Khi benchmark xong, điền kết quả
```
@bench update B1
Kết quả: p50=12ms, p95=45ms, p99=89ms, DB QPS cold=8200, warm=120
```

---

## 📚 Tech Stack

| Thành phần | Công nghệ | Ghi chú |
|-----------|----------|---------|
| Framework | Spring Boot 3.x | WebMVC (không cần reactive) |
| Java | Java 17+ | Records, sealed classes được phép |
| Primary DB | PostgreSQL 15+ | Leader node |
| Read Replica | PostgreSQL streaming replication | 1 follower tối thiểu |
| Cache | Redis 7+ | Standalone hoặc Cluster |
| Local cache | Caffeine | L1 cache trên app server (task 4.1) |
| Container | Docker + Docker Compose | Toàn bộ stack |
| Orchestration | Kubernetes (Minikube) | Task 5.2 |
| Load test | k6 | Scripts trong load-test/ |
| Metrics | Prometheus + Grafana | Optional nhưng khuyến khích |
| Build | Maven | |
| Test | JUnit 5 + Spring Test | |