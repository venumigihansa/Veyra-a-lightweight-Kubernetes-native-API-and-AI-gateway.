import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
  scenarios: {
    steady_http: { executor: 'constant-arrival-rate', rate: 100, timeUnit: '1s', duration: '5m', preAllocatedVUs: 20 },
  },
  thresholds: { http_req_failed: ['rate<0.01'], http_req_duration: ['p(95)<250'] },
};

export default function () {
  const response = http.get(`${__ENV.GATEWAY_URL || 'http://localhost:8080'}/api/products`, {
    headers: { 'X-API-Key': __ENV.GATEWAY_API_KEY || '' },
  });
  check(response, { 'successful response': value => value.status === 200 });
  sleep(0.05);
}
