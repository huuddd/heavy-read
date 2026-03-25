# Read-Heavy Content Delivery Platform

> Capstone Thạc sĩ Kỹ thuật Phần mềm — Thiết kế và Hiện thực một Read-Heavy Content Delivery Platform ở Quy mô Lớn

## Tech Stack

| Tầng | Công nghệ | Version |
|---|---|---|
| Backend | Java + Spring Boot | 17+ / 3.x |
| Primary DB | PostgreSQL (Leader) | 15 |
| Read Replica | PostgreSQL (Follower) | 15 |
| Cache | Redis (Standalone) | 7 |
| Local Cache | Caffeine | TBD |
| Containerization | Docker + Docker Compose | latest |
| Orchestration | Kubernetes (Minikube) | TBD |
| Load Test | k6 | TBD |

## Quick Start

### Yêu cầu
- Docker + Docker Compose v2
- Java 17+ (để build Spring Boot app)
- k6 (để chạy load test)

### Chạy toàn bộ stack (Docker)

```bash
cd source/content-platform
docker-compose up -d
```

### Chạy app local (IDE / CLI) — DB + Redis vẫn chạy trong Docker

```bash
# 1. Start infra only
docker-compose up -d pg-leader pg-follower redis

# 2. Run Spring Boot với profile local
cd source/content-platform
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

### Kiểm tra services

```bash
# PostgreSQL Leader (R/W)
psql -h localhost -p 5432 -U app_user -d content_platform

# PostgreSQL Follower (R/O)
psql -h localhost -p 5433 -U app_user -d content_platform

# Redis
redis-cli -h localhost -p 6379 ping

# Spring Boot App — Health check
curl http://localhost:8080/actuator/health
```

### Kiểm tra replication status

```sql
-- Trên Leader: xem follower đang connected
SELECT * FROM pg_stat_replication;

-- Trên Follower: xem replication status
SELECT * FROM pg_stat_wal_receiver;
```

## Cấu trúc project

```
source/content-platform/
├── docker-compose.yml              ← Docker Compose: PG leader/follower + Redis + App
├── Dockerfile                      ← Task 1.3: Multi-stage build (JDK → JRE ~200MB)
├── pom.xml                         ← Task 1.3: Spring Boot 3.2.5 + Java 17
├── .dockerignore
├── mvnw / mvnw.cmd                 ← Maven Wrapper
├── docker/
│   ├── pg-leader/
│   │   ├── postgresql.conf         ← PG leader config (wal_level=replica)
│   │   ├── pg_hba.conf             ← Authentication rules
│   │   ├── init-leader.sh          ← Create replication user + slot
│   │   ├── 02-schema.sql           ← Task 1.2: Tables + triggers
│   │   ├── 03-seed.sql             ← Task 1.2: Seed 100k content + 10k users
│   │   └── 04-indexes.sql          ← Task 1.2: Indexes + ANALYZE
│   ├── pg-follower/
│   │   └── init-follower.sh        ← pg_basebackup + standby config
│   └── redis/
│       └── redis.conf              ← Redis cache config (256mb, allkeys-lru)
├── k8s/                            ← Task 5.2: Kubernetes manifests
│   ├── namespace.yaml             (isolate resources)
│   ├── configmap.yaml             (non-sensitive app config)
│   ├── secret.yaml                (DB/Redis passwords, signed URL key)
│   ├── deployment.yaml            (2 replicas, probes, resources)
│   ├── service.yaml               (NodePort:30080)
│   └── hpa.yaml                   (auto-scale 2-10 pods, CPU 70%)
└── src/main/java/com/example/platform/
    ├── ContentPlatformApplication.java  ← Main entry point
    ├── config/
    │   ├── RedisConfig.java         ← RedisTemplate + JSON serialization
    │   ├── JacksonConfig.java       ← ObjectMapper + JavaTimeModule
    │   └── datasource/              ← Task 2.3: Read replica routing
    │       ├── DataSourceType.java      (enum: LEADER, FOLLOWER)
    │       ├── DataSourceContextHolder.java (ThreadLocal routing key)
    │       ├── RoutingDataSource.java   (AbstractRoutingDataSource)
    │       ├── DataSourceConfig.java    (dual HikariCP pools)
    │       └── TransactionRoutingAspect.java (AOP: readOnly → follower)
    ├── cache/                         ← Task 3.x + 4.x: Cache layer
    │   ├── CacheKeyBuilder.java       (centralized cache key factory)
    │   ├── CacheService.java          (RedisTemplate wrapper + fault tolerance)
    │   ├── CacheStatus.java           (enum: HIT, MISS)
    │   ├── CachedResult.java          (generic wrapper: data + status)
    │   ├── CacheTtlProperties.java    (Task 3.2: TTL config per data type)
    │   ├── HotKeyCoalescer.java       (Task 4.1: ConcurrentHashMap + CompletableFuture)
    │   ├── KeyFanoutCache.java        (Task 4.2: shard hot key → N replicas)
    │   ├── StampedeGuard.java         (Task 4.3: probabilistic early refresh)
    │   └── VersionedCacheService.java (Task 4.4: versioned key read/write)
    ├── cdn/                          ← Task 5.1: CDN layer
    │   ├── SignedUrlService.java      (HMAC-SHA256 signed URL generation + verify)
    │   └── CacheControlService.java   (Cache-Control header per content type)
    ├── content/
    │   ├── Content.java             ← JPA entity
    │   ├── ContentMetadata.java     ← JPA entity (tách cho TTL cache khác)
    │   ├── ContentRepository.java   ← + cursor-based feed queries
    │   ├── ContentMetadataRepository.java
    │   ├── ContentService.java      ← Task 3.1: + cache-aside (Redis)
    │   ├── ContentController.java   ← Task 3.1: + X-Cache HIT/MISS header
    │   └── dto/
    │       ├── ContentResponse.java
    │       ├── ContentMetadataResponse.java
    │       └── CreateContentRequest.java
    ├── user/
    │   ├── User.java                ← JPA entity (có version column)
    │   ├── UserRepository.java
    │   ├── UserService.java         ← Task 3.1: + cache-aside + invalidation
    │   ├── UserController.java      ← Task 3.1: + X-Cache HIT/MISS header
    │   └── dto/
    │       ├── UserProfileResponse.java
    │       └── UpdateProfileRequest.java
    ├── feed/
    │   ├── FeedEntry.java           ← Task 2.2: JPA entity mapping feed_view MV
    │   ├── FeedEntryRepository.java ← Task 2.2: Read-only repo cho MV
    │   ├── FeedService.java         ← Task 2.2: Refactored — query MV thay vì JOIN
    │   ├── FeedViewRefreshScheduler.java ← Task 2.2: @Scheduled refresh MV (30s)
    │   ├── FeedController.java      ← Task 2.1: GET /api/v1/feed
    │   └── dto/
    │       ├── FeedItemResponse.java
    │       └── FeedResponse.java
    └── common/
        ├── ResourceNotFoundException.java
        └── GlobalExceptionHandler.java
```

## Task Progress

- [x] **1.1** Docker Compose Setup — PG leader/follower + Redis
- [x] **1.2** Database Schema + Seed Data
- [x] **1.3** Spring Boot Project Scaffold
- [x] **2.1** CRUD Endpoints + Indexing
- [x] **2.2** Materialized View / Denormalized Feed
- [x] **2.3** Read Replica Routing
- [x] **3.1** Cache-Aside Pattern (Redis)
- [x] **3.2** TTL Strategy
- [x] **3.3** Cache Invalidation on Write
- [x] **4.1** Hot Key — Request Coalescing
- [x] **4.2** Hot Key — Cache Key Fanout
- [x] **4.3** Cache Stampede Fix
- [x] **4.4** Cache Versioning
- [x] **5.1** Signed URL + Cache-Control Headers
- [x] **5.2** Kubernetes Deployment
- [ ] **6.1** Load Test Scripts (k6)
- [ ] **6.2** Benchmark Tables
- [ ] **6.3** Architecture Report
