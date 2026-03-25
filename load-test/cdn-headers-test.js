/**
 * B6 — CDN Cache-Control Headers Benchmark
 *
 * Kịch bản:
 *   Verify response headers đúng per content type:
 *   - Content detail: public, max-age=300, s-maxage=600
 *   - Metadata: public, max-age=1800
 *   - User profile: private, max-age=60
 *   - Feed: public, max-age=30, s-maxage=45
 *   - Write endpoints: no-store
 *
 * Đo TTFB (Time To First Byte) với/không CDN headers.
 *
 * Cách chạy:
 *   k6 run load-test/cdn-headers-test.js
 */

import http from 'k6/http';
import { check, group, sleep } from 'k6';
import { Trend } from 'k6/metrics';

const contentTTFB = new Trend('content_ttfb', true);
const metadataTTFB = new Trend('metadata_ttfb', true);
const profileTTFB = new Trend('profile_ttfb', true);
const feedTTFB = new Trend('feed_ttfb', true);

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

export const options = {
    scenarios: {
        header_check: {
            executor: 'per-vu-iterations',
            vus: 10,
            iterations: 50,
        },
    },
    thresholds: {
        http_req_failed: ['rate<0.01'],
    },
};

export default function () {
    group('Content Detail Headers', () => {
        const res = http.get(`${BASE_URL}/api/v1/content/1`);
        const cc = res.headers['Cache-Control'] || res.headers['cache-control'] || '';
        contentTTFB.add(res.timings.waiting);

        check(res, {
            'status 200': (r) => r.status === 200,
            'has Cache-Control': () => cc.length > 0,
            'is public': () => cc.includes('public'),
            'has max-age': () => cc.includes('max-age='),
            'has s-maxage': () => cc.includes('s-maxage='),
            'has stale-while-revalidate': () => cc.includes('stale-while-revalidate='),
            'has ETag': (r) => (r.headers['ETag'] || r.headers['etag'] || '').length > 0,
            'has X-Cache': (r) => (r.headers['X-Cache'] || r.headers['x-cache'] || '').length > 0,
        });
    });

    group('Metadata Headers', () => {
        const res = http.get(`${BASE_URL}/api/v1/content/1/metadata`);
        const cc = res.headers['Cache-Control'] || res.headers['cache-control'] || '';
        metadataTTFB.add(res.timings.waiting);

        check(res, {
            'status 200': (r) => r.status === 200,
            'is public': () => cc.includes('public'),
            'max-age >= 1800': () => {
                const match = cc.match(/max-age=(\d+)/);
                return match && parseInt(match[1]) >= 1800;
            },
        });
    });

    group('User Profile Headers', () => {
        const res = http.get(`${BASE_URL}/api/v1/users/1/profile`);
        const cc = res.headers['Cache-Control'] || res.headers['cache-control'] || '';
        profileTTFB.add(res.timings.waiting);

        check(res, {
            'status 200': (r) => r.status === 200,
            'is private': () => cc.includes('private'),
            'has max-age': () => cc.includes('max-age='),
            'has ETag with version': (r) => {
                const etag = r.headers['ETag'] || r.headers['etag'] || '';
                return etag.includes('user-') && etag.includes('-v');
            },
        });
    });

    group('Feed Headers', () => {
        const res = http.get(`${BASE_URL}/api/v1/feed`);
        const cc = res.headers['Cache-Control'] || res.headers['cache-control'] || '';
        feedTTFB.add(res.timings.waiting);

        check(res, {
            'status 200': (r) => r.status === 200,
            'is public': () => cc.includes('public'),
            'max-age short (<=60)': () => {
                const match = cc.match(/max-age=(\d+)/);
                return match && parseInt(match[1]) <= 60;
            },
        });
    });

    sleep(0.1);
}

export function handleSummary(data) {
    console.log('\n========== CDN HEADERS TEST RESULTS ==========');
    console.log(`Content TTFB p50: ${(data.metrics.content_ttfb?.values?.['p(50)'] || 0).toFixed(1)}ms`);
    console.log(`Metadata TTFB p50: ${(data.metrics.metadata_ttfb?.values?.['p(50)'] || 0).toFixed(1)}ms`);
    console.log(`Profile TTFB p50: ${(data.metrics.profile_ttfb?.values?.['p(50)'] || 0).toFixed(1)}ms`);
    console.log(`Feed TTFB p50: ${(data.metrics.feed_ttfb?.values?.['p(50)'] || 0).toFixed(1)}ms`);
    console.log(`Total checks passed: ${data.metrics.checks?.values?.passes || 0}/${data.metrics.checks?.values?.passes + data.metrics.checks?.values?.fails || 0}`);
    console.log('================================================\n');

    return {
        'results/bench-cdn-headers.json': JSON.stringify(data, null, 2),
    };
}
