/**
 * B4 + B5 — Cache Stampede Benchmark
 *
 * Kịch bản:
 *   B4: TTL expire → 500 concurrent users → DB QPS spike (no fix)
 *   B5: Có StampedeGuard (PER) → DB QPS ổn định
 *
 * Cách mô phỏng stampede:
 *   1. SET cache key với TTL=5s (rất ngắn)
 *   2. 500 concurrent users liên tục GET cùng content
 *   3. Sau 5s: TTL expire → tất cả MISS → DB spike
 *   4. Đo DB QPS spike trước/sau fix
 *
 * Cách chạy:
 *   # B4 — Stampede without fix (disable StampedeGuard nếu cần)
 *   k6 run --env SCENARIO=no_fix load-test/stampede-test.js
 *
 *   # B5 — Stampede with PER fix (default)
 *   k6 run --env SCENARIO=with_fix load-test/stampede-test.js
 *
 * Trước khi chạy B4/B5:
 *   # Set short TTL để trigger stampede nhanh
 *   # Trong application.yml: app.cache.ttl.content-detail-minutes: 0.08 (5 giây)
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend, Counter } from 'k6/metrics';

const cacheHitRate = new Rate('cache_hit_rate');
const cacheMissRate = new Rate('cache_miss_rate');
const stampedeLatency = new Trend('stampede_latency', true);
const missCount = new Counter('cache_miss_count');

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const SCENARIO = __ENV.SCENARIO || 'with_fix';
// Dùng 1 content ID cố định để trigger stampede khi TTL expire
const STAMPEDE_ID = __ENV.STAMPEDE_ID || '42';

export const options = {
    scenarios: {
        stampede_simulation: {
            executor: 'constant-arrival-rate',
            rate: 500,              // 500 req/s
            timeUnit: '1s',
            duration: '30s',        // 30s > TTL 5s → đảm bảo TTL expire trong test
            preAllocatedVUs: 100,
            maxVUs: 500,
        },
    },
    thresholds: {
        http_req_duration: ['p(95)<2000'],  // stampede có thể gây latency cao
        http_req_failed: ['rate<0.05'],
    },
    tags: {
        scenario: SCENARIO,
    },
};

export default function () {
    const url = `${BASE_URL}/api/v1/content/${STAMPEDE_ID}`;

    const res = http.get(url, {
        tags: { name: 'GET_stampede' },
    });

    const xCache = res.headers['X-Cache'] || res.headers['x-cache'] || 'UNKNOWN';
    const isHit = xCache === 'HIT';
    cacheHitRate.add(isHit);
    cacheMissRate.add(!isHit);
    stampedeLatency.add(res.timings.duration);

    if (!isHit) {
        missCount.add(1);
    }

    check(res, {
        'status is 200': (r) => r.status === 200,
    });

    // Không sleep — maximum concurrent pressure
}

export function handleSummary(data) {
    const scenario = SCENARIO;
    const totalReqs = data.metrics.http_reqs?.values?.count || 0;
    const misses = data.metrics.cache_miss_count?.values?.count || 0;

    console.log(`\n========== STAMPEDE TEST (${scenario.toUpperCase()}) ==========`);
    console.log(`Total requests: ${totalReqs}`);
    console.log(`Cache Hit Rate: ${(data.metrics.cache_hit_rate?.values?.rate * 100 || 0).toFixed(1)}%`);
    console.log(`Cache Misses: ${misses} (= DB queries without coalescing)`);
    console.log(`p50: ${(data.metrics.stampede_latency?.values?.['p(50)'] || 0).toFixed(1)}ms`);
    console.log(`p95: ${(data.metrics.stampede_latency?.values?.['p(95)'] || 0).toFixed(1)}ms`);
    console.log(`p99: ${(data.metrics.stampede_latency?.values?.['p(99)'] || 0).toFixed(1)}ms`);
    console.log(`Error rate: ${((data.metrics.http_req_failed?.values?.rate || 0) * 100).toFixed(2)}%`);
    console.log(`================================================\n`);

    return {
        [`results/bench-stampede-${scenario}.json`]: JSON.stringify(data, null, 2),
    };
}
