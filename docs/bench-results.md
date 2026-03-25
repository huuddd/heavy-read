# Benchmark Results — Read-Heavy Content Delivery Platform

> Tất cả benchmark chạy trên cùng environment. Số liệu thực tế sau khi chạy k6 scripts.
> Điền kết quả vào bảng sau mỗi lần chạy benchmark.

---

## Environment

| Component | Spec |
|---|---|
| **App** | Spring Boot 3.x, Java 17, 1 instance (Docker) |
| **PostgreSQL Leader** | 1 instance, shared_buffers=256MB |
| **PostgreSQL Follower** | 1 read replica, streaming replication |
| **Redis** | 1 instance, maxmemory=256MB, allkeys-lru |
| **k6** | Latest version, chạy local |
| **Machine** | (ghi spec máy chạy test: CPU, RAM, OS) |

---

## B1 — Cold vs Warm Cache

**Script:** `load-test/cold-warm-cache.js` | **Load:** 200 req/s × 60s

| Metric | Cold Cache | Warm Cache | Improvement |
|---|---|---|---|
| **p50 (ms)** | _pending_ | _pending_ | _pending_ |
| **p95 (ms)** | _pending_ | _pending_ | _pending_ |
| **p99 (ms)** | _pending_ | _pending_ | _pending_ |
| **Cache Hit Rate** | ~0% | _pending_ | _pending_ |
| **DB QPS** | _pending_ | _pending_ | _pending_ |
| **Error Rate** | _pending_ | _pending_ | _pending_ |
| **Throughput (req/s)** | _pending_ | _pending_ | _pending_ |

**Lệnh chạy:**
```bash
# Cold cache
docker exec redis redis-cli FLUSHALL
k6 run --env PHASE=cold load-test/cold-warm-cache.js

# Warm cache (chạy ngay sau cold — cache đã populated)
k6 run --env PHASE=warm load-test/cold-warm-cache.js
```

**Phân tích:**
- Cold cache: mọi request → DB query → latency cao, DB QPS cao
- Warm cache: mọi request → Redis HIT → latency thấp, DB QPS ~0
- Improvement = (cold - warm) / cold × 100%

---

## Baseline — No Cache

**Script:** `load-test/baseline-no-cache.js` | **Load:** 200 req/s × 60s

| Metric | No Cache (Baseline) |
|---|---|
| **p50 (ms)** | _pending_ |
| **p95 (ms)** | _pending_ |
| **p99 (ms)** | _pending_ |
| **Cache Hit Rate** | 0% |
| **DB QPS** | _pending_ |
| **Error Rate** | _pending_ |
| **Throughput (req/s)** | _pending_ |

**Lệnh chạy:**
```bash
docker exec redis redis-cli FLUSHALL
k6 run load-test/baseline-no-cache.js
```

---

## B2 + B3 — Hot Key

**Script:** `load-test/hot-key-test.js` | **Load:** 1000 req/s × 30s → 1 content ID

| Metric | B2: No Coalescing | B3: With Coalescing + Fanout | Improvement |
|---|---|---|---|
| **p50 (ms)** | _pending_ | _pending_ | _pending_ |
| **p95 (ms)** | _pending_ | _pending_ | _pending_ |
| **p99 (ms)** | _pending_ | _pending_ | _pending_ |
| **Cache Hit Rate** | _pending_ | _pending_ | _pending_ |
| **DB QPS** | _pending_ | _pending_ | _pending_ |
| **Error Rate** | _pending_ | _pending_ | _pending_ |
| **RPS Achieved** | _pending_ | _pending_ | _pending_ |

**Lệnh chạy:**
```bash
# B2 — Without protection
k6 run --env SCENARIO=no_fix load-test/hot-key-test.js

# B3 — With coalescing + fanout
k6 run --env SCENARIO=with_fix load-test/hot-key-test.js
```

**Phân tích:**
- B2: hot key → Redis single-thread bottleneck → latency tăng
- B3: coalescing (task 4.1) → 1 DB query per miss; fanout (task 4.2) → load ÷8
- DB QPS reduction = key metric (expect 100-1000x giảm)

---

## B4 + B5 — Cache Stampede

**Script:** `load-test/stampede-test.js` | **Load:** 500 req/s × 30s, TTL=5s

| Metric | B4: No StampedeGuard | B5: With PER Fix | Improvement |
|---|---|---|---|
| **p50 (ms)** | _pending_ | _pending_ | _pending_ |
| **p95 (ms)** | _pending_ | _pending_ | _pending_ |
| **p99 (ms)** | _pending_ | _pending_ | _pending_ |
| **Cache Hit Rate** | _pending_ | _pending_ | _pending_ |
| **Cache Misses** | _pending_ | _pending_ | _pending_ |
| **DB QPS Spike** | _pending_ | _pending_ | _pending_ |
| **Error Rate** | _pending_ | _pending_ | _pending_ |

**Lệnh chạy:**
```bash
# Trước khi test: set TTL ngắn trong application.yml
# app.cache.ttl.content-detail-minutes: 0.08 (≈5 giây)

# B4 — Without StampedeGuard
k6 run --env SCENARIO=no_fix load-test/stampede-test.js

# B5 — With PER fix
k6 run --env SCENARIO=with_fix load-test/stampede-test.js
```

**Phân tích:**
- B4: TTL expire mỗi 5s → 500 concurrent miss → DB QPS spike
- B5: StampedeGuard refresh trước expire → DB QPS ổn định
- Key metric: DB QPS spike magnitude (expect 10-100x giảm)

---

## B6 — CDN Cache-Control Headers

**Script:** `load-test/cdn-headers-test.js` | **Load:** 10 VUs × 50 iterations

| Endpoint | Cache-Control | ETag | Checks Passed |
|---|---|---|---|
| `GET /content/{id}` | `public, max-age=300, s-maxage=600, SWR=3600` | _pending_ | _pending_ |
| `GET /content/{id}/metadata` | `public, max-age=1800, s-maxage=3600` | N/A | _pending_ |
| `GET /users/{id}/profile` | `private, max-age=60, SWR=120` | _pending_ | _pending_ |
| `GET /feed` | `public, max-age=30, s-maxage=45` | N/A | _pending_ |

| Metric | TTFB p50 (ms) |
|---|---|
| Content Detail | _pending_ |
| Metadata | _pending_ |
| User Profile | _pending_ |
| Feed | _pending_ |

**Lệnh chạy:**
```bash
k6 run load-test/cdn-headers-test.js
```

---

## Bảng Tổng Hợp

| Kịch bản | p50 (ms) | p95 (ms) | p99 (ms) | DB QPS | Cache Hit % | Error % |
|---|---|---|---|---|---|---|
| No cache (baseline) | _pending_ | _pending_ | _pending_ | _pending_ | 0% | _pending_ |
| Cold cache | _pending_ | _pending_ | _pending_ | _pending_ | ~0% | _pending_ |
| Warm cache | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |
| Hot key — no coalescing | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |
| Hot key — with coalescing | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |
| Stampede — no fix | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |
| Stampede — with PER | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ | _pending_ |

---

## Kết luận từ Benchmark

> Điền sau khi có đầy đủ số liệu.

1. **Cache impact**: Warm cache giảm latency _pending_% so với no cache
2. **Hot key protection**: Coalescing + fanout giảm DB QPS _pending_x
3. **Stampede guard**: PER giảm DB QPS spike _pending_x khi TTL expire
4. **CDN headers**: Tất cả endpoints trả đúng Cache-Control per content type
