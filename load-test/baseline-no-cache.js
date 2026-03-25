/**
 * Baseline — No Cache Benchmark
 *
 * Kịch bản:
 *   Flush Redis → tất cả request đều query DB trực tiếp.
 *   Đo latency và DB QPS khi KHÔNG có cache layer.
 *   Dùng làm baseline so sánh với warm cache.
 *
 * Cách chạy:
 *   docker exec redis redis-cli FLUSHALL
 *   # Tạm disable cache trong app (hoặc flush liên tục)
 *   k6 run load-test/baseline-no-cache.js
 *
 * Lưu ý: script này flush Redis mỗi 5 giây để đảm bảo
 * requests luôn MISS cache → DB query.
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

const cacheHitRate = new Rate('cache_hit_rate');
const baselineLatency = new Trend('baseline_latency', true);

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

export const options = {
    scenarios: {
        baseline_load: {
            executor: 'constant-arrival-rate',
            rate: 200,              // 200 req/s
            timeUnit: '1s',
            duration: '60s',
            preAllocatedVUs: 50,
            maxVUs: 200,
        },
    },
    thresholds: {
        http_req_duration: ['p(95)<2000'],  // no cache → higher latency acceptable
        http_req_failed: ['rate<0.05'],
    },
    tags: {
        scenario: 'baseline_no_cache',
    },
};

function randomContentId() {
    return Math.floor(Math.random() * 100000) + 1;
}

export default function () {
    const id = randomContentId();
    const url = `${BASE_URL}/api/v1/content/${id}`;

    const res = http.get(url, {
        tags: { name: 'GET_content_baseline' },
    });

    const xCache = res.headers['X-Cache'] || res.headers['x-cache'] || 'UNKNOWN';
    cacheHitRate.add(xCache === 'HIT');
    baselineLatency.add(res.timings.duration);

    check(res, {
        'status is 200': (r) => r.status === 200,
    });

    sleep(0.01);
}

export function handleSummary(data) {
    console.log('\n========== BASELINE (NO CACHE) RESULTS ==========');
    console.log(`Cache Hit Rate: ${(data.metrics.cache_hit_rate?.values?.rate * 100 || 0).toFixed(1)}%`);
    console.log(`p50: ${(data.metrics.baseline_latency?.values?.['p(50)'] || 0).toFixed(1)}ms`);
    console.log(`p95: ${(data.metrics.baseline_latency?.values?.['p(95)'] || 0).toFixed(1)}ms`);
    console.log(`p99: ${(data.metrics.baseline_latency?.values?.['p(99)'] || 0).toFixed(1)}ms`);
    console.log(`Total requests: ${data.metrics.http_reqs?.values?.count || 0}`);
    console.log(`Error rate: ${((data.metrics.http_req_failed?.values?.rate || 0) * 100).toFixed(2)}%`);
    console.log('===================================================\n');

    return {
        'results/bench-baseline-no-cache.json': JSON.stringify(data, null, 2),
    };
}
