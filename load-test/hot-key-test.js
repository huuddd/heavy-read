/**
 * B2 + B3 — Hot Key Benchmark
 *
 * Kịch bản:
 *   B2: 10,000 req/s → 1 content ID (hot key) — đo DB QPS, error rate
 *   B3: So sánh có/không coalescing + fanout
 *
 * Hot key problem: tất cả traffic tập trung vào 1 key
 *   → Redis single-thread bottleneck (B2)
 *   → Cache miss → thundering herd to DB (B2)
 *   → Coalescing + fanout giải quyết (B3)
 *
 * Cách chạy:
 *   # B2 — Hot key without protection (disable coalescing nếu cần)
 *   k6 run --env SCENARIO=no_fix load-test/hot-key-test.js
 *
 *   # B3 — Hot key with coalescing + fanout (default)
 *   k6 run --env SCENARIO=with_fix load-test/hot-key-test.js
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend, Counter } from 'k6/metrics';

const cacheHitRate = new Rate('cache_hit_rate');
const hotKeyLatency = new Trend('hot_key_latency', true);
const requestCount = new Counter('request_count');

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const SCENARIO = __ENV.SCENARIO || 'with_fix';
// Hot key: content ID 1 (viral content)
const HOT_KEY_ID = __ENV.HOT_KEY_ID || '1';

export const options = {
    scenarios: {
        hot_key_blast: {
            executor: 'constant-arrival-rate',
            rate: 1000,             // 1000 req/s (scale down từ 10k cho local test)
            timeUnit: '1s',
            duration: '30s',
            preAllocatedVUs: 100,
            maxVUs: 500,
        },
    },
    thresholds: {
        http_req_duration: ['p(95)<1000'],
        http_req_failed: ['rate<0.05'],     // 5% error acceptable cho stress test
    },
    tags: {
        scenario: SCENARIO,
    },
};

export default function () {
    const url = `${BASE_URL}/api/v1/content/${HOT_KEY_ID}`;

    const res = http.get(url, {
        tags: { name: 'GET_hot_key' },
    });

    const xCache = res.headers['X-Cache'] || res.headers['x-cache'] || 'UNKNOWN';
    cacheHitRate.add(xCache === 'HIT');
    hotKeyLatency.add(res.timings.duration);
    requestCount.add(1);

    check(res, {
        'status is 200': (r) => r.status === 200,
        'response has data': (r) => r.body && r.body.length > 0,
    });

    // Không sleep — maximum pressure on hot key
}

export function handleSummary(data) {
    const scenario = SCENARIO;
    console.log(`\n========== HOT KEY TEST (${scenario.toUpperCase()}) ==========`);
    console.log(`Total requests: ${data.metrics.request_count?.values?.count || 0}`);
    console.log(`Cache Hit Rate: ${(data.metrics.cache_hit_rate?.values?.rate * 100 || 0).toFixed(1)}%`);
    console.log(`p50: ${(data.metrics.hot_key_latency?.values?.['p(50)'] || 0).toFixed(1)}ms`);
    console.log(`p95: ${(data.metrics.hot_key_latency?.values?.['p(95)'] || 0).toFixed(1)}ms`);
    console.log(`p99: ${(data.metrics.hot_key_latency?.values?.['p(99)'] || 0).toFixed(1)}ms`);
    console.log(`Error rate: ${((data.metrics.http_req_failed?.values?.rate || 0) * 100).toFixed(2)}%`);
    console.log(`RPS achieved: ${(data.metrics.http_reqs?.values?.rate || 0).toFixed(0)}`);
    console.log(`================================================\n`);

    return {
        [`results/bench-hot-key-${scenario}.json`]: JSON.stringify(data, null, 2),
    };
}
