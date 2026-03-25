/**
 * B1 — Cold vs Warm Cache Benchmark
 *
 * Kịch bản:
 *   Phase 1 (cold): Flush Redis → tất cả request đều MISS → DB query
 *   Phase 2 (warm): Cache đã populated → tất cả request đều HIT → Redis only
 *
 * Metrics cần thu thập:
 *   - p50/p95/p99 latency (cold vs warm)
 *   - Cache hit rate (X-Cache header)
 *   - DB QPS (monitor via pg_stat_statements)
 *   - Error rate
 *
 * Cách chạy:
 *   # Phase 1 — Cold cache (flush Redis trước)
 *   docker exec redis redis-cli FLUSHALL
 *   k6 run --env PHASE=cold load-test/cold-warm-cache.js
 *
 *   # Phase 2 — Warm cache (sau phase 1, cache đã populated)
 *   k6 run --env PHASE=warm load-test/cold-warm-cache.js
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

// Custom metrics
const cacheHitRate = new Rate('cache_hit_rate');
const contentLatency = new Trend('content_latency', true);

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const PHASE = __ENV.PHASE || 'warm';

export const options = {
    scenarios: {
        constant_load: {
            executor: 'constant-arrival-rate',
            rate: 200,              // 200 req/s
            timeUnit: '1s',
            duration: '60s',        // 1 phút mỗi phase
            preAllocatedVUs: 50,
            maxVUs: 200,
        },
    },
    thresholds: {
        http_req_duration: ['p(95)<500'],   // p95 < 500ms
        http_req_failed: ['rate<0.01'],     // error rate < 1%
    },
    tags: {
        phase: PHASE,
    },
};

// Content IDs: random trong range 1-100000 (seed data)
function randomContentId() {
    return Math.floor(Math.random() * 100000) + 1;
}

export default function () {
    const id = randomContentId();
    const url = `${BASE_URL}/api/v1/content/${id}`;

    const res = http.get(url, {
        tags: { name: 'GET_content' },
    });

    // Track cache hit/miss từ X-Cache header
    const xCache = res.headers['X-Cache'] || res.headers['x-cache'] || 'UNKNOWN';
    cacheHitRate.add(xCache === 'HIT');
    contentLatency.add(res.timings.duration);

    check(res, {
        'status is 200': (r) => r.status === 200,
        'has X-Cache header': (r) => r.headers['X-Cache'] !== undefined || r.headers['x-cache'] !== undefined,
        'has Cache-Control header': (r) => r.headers['Cache-Control'] !== undefined || r.headers['cache-control'] !== undefined,
    });

    sleep(0.01); // 10ms think time
}

export function handleSummary(data) {
    const phase = PHASE;
    console.log(`\n========== ${phase.toUpperCase()} CACHE RESULTS ==========`);
    console.log(`Cache Hit Rate: ${(data.metrics.cache_hit_rate?.values?.rate * 100 || 0).toFixed(1)}%`);
    console.log(`p50: ${(data.metrics.content_latency?.values?.['p(50)'] || 0).toFixed(1)}ms`);
    console.log(`p95: ${(data.metrics.content_latency?.values?.['p(95)'] || 0).toFixed(1)}ms`);
    console.log(`p99: ${(data.metrics.content_latency?.values?.['p(99)'] || 0).toFixed(1)}ms`);
    console.log(`Total requests: ${data.metrics.http_reqs?.values?.count || 0}`);
    console.log(`Error rate: ${((data.metrics.http_req_failed?.values?.rate || 0) * 100).toFixed(2)}%`);
    console.log(`================================================\n`);

    return {
        [`results/bench-cold-warm-${phase}.json`]: JSON.stringify(data, null, 2),
    };
}
