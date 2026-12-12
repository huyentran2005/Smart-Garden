import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { createApp } from '../server.js';
import { createMock } from '../mock.js';

const listen = (server) => new Promise((resolve) => {
  server.listen(0, '127.0.0.1', () => resolve(`http://127.0.0.1:${server.address().port}`));
});
const own = { 'X-Requested-With': 'smart-garden' };

test('chuyển tiếp đúng method, đường dẫn, tham số, nội dung và mã trả về', async (t) => {
  const seen = [];
  const upstream = http.createServer(async (req, res) => {
    let body = '';
    for await (const chunk of req) body += chunk;
    seen.push([req.method, req.url, body]);
    if (req.method === 'DELETE') return res.writeHead(204).end();
    res.writeHead(409, { 'Content-Type': 'application/problem+json' });
    res.end('{"code":"WATER_EMPTY"}');
  });
  const app = createApp({ backendUrl: await listen(upstream) });
  const base = await listen(app);
  t.after(() => { app.close(); upstream.close(); });

  const on = await fetch(`${base}/api/pump/on`, { method: 'POST', headers: own, body: '{"durationSeconds":60}' });
  assert.equal(on.status, 409);
  assert.equal(on.headers.get('content-type'), 'application/problem+json');
  assert.equal((await fetch(`${base}/api/schedules/3/skip?date=2026-11-29`, { method: 'DELETE', headers: own })).status, 204);
  assert.deepEqual(seen, [
    ['POST', '/api/pump/on', '{"durationSeconds":60}'],
    ['DELETE', '/api/schedules/3/skip?date=2026-11-29', ''],
  ]);

  for (const method of ['POST', 'PATCH', 'PUT', 'DELETE']) {
    const path = method === 'POST' ? '/api/pump/on' : method === 'PATCH' ? '/api/schedules/enabled' : '/api/schedules/1';
    assert.equal((await fetch(base + path, { method })).status, 403, method);
  }
  assert.equal((await fetch(`${base}/api/pump/on`, { method: 'POST', headers: { ...own, Origin: 'http://evil.example' } })).status, 403);
  assert.equal((await fetch(`${base}/api/actuator`)).status, 404);
  assert.equal((await fetch(`${base}/api/schedules`, { method: 'POST', headers: own, body: 'x'.repeat(20_000) })).status, 413);
  assert.equal((await fetch(`${base}/..%2f.env.example`)).status, 404);
  assert.equal(seen.length, 2);
});

test('báo lỗi khi backend không chạy', async (t) => {
  const app = createApp({ backendUrl: 'http://127.0.0.1:1' });
  const base = await listen(app);
  t.after(() => app.close());
  const response = await fetch(`${base}/api/pump/status`);
  assert.equal(response.status, 502);
  assert.equal((await response.json()).code, 'BACKEND_UNREACHABLE');
});

test('giả lập: bật theo thời lượng, tự dừng, nghỉ rồi bật lại', () => {
  let time = Date.parse('2026-11-28T05:00:00Z');
  const mock = createMock(() => time);
  const call = (method, path, body) => mock.handle(method, new URL(path, 'http://x'), body);
  assert.equal(call('POST', '/api/pump/on', { durationSeconds: 60 }).body.activeRun.remainingSeconds, 60);
  assert.equal(call('POST', '/api/pump/auto').status, 409);
  time += 61_000;
  assert.equal(call('GET', '/api/pump/status').body.pumpRunning, false);
  assert.equal(call('GET', '/api/pump/status').body.mode, 'automatic');
  assert.equal(call('POST', '/api/pump/on').body.code, 'COOLING_DOWN');
  time += 60_000;
  assert.equal(call('POST', '/api/pump/on').body.activeRun.untilStopped, true);
});
