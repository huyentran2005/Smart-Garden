import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { createApp } from '../server.js';
import { createMock } from '../mock.js';

const listen = (server) => new Promise((resolve) => {
  server.listen(0, '127.0.0.1', () => resolve(`http://127.0.0.1:${server.address().port}`));
});
const own = { 'X-Requested-With': 'smart-garden' };

test('chuyển tiếp đúng API và gắn khóa bơm ở phía máy chủ', async (t) => {
  const seen = [];
  const upstream = http.createServer((req, res) => {
    seen.push([req.method, req.url, req.headers['x-api-key']]);
    res.writeHead(req.url === '/api/pump/on' ? 409 : 200, { 'Content-Type': 'application/json' });
    res.end('{"message":"water tank is empty"}');
  });
  const target = await listen(upstream);
  const app = createApp({ backendUrl: target, esp32Url: target, pumpApiKey: 'secret' });
  const base = await listen(app);
  t.after(() => { app.close(); upstream.close(); });

  assert.equal((await fetch(`${base}/api/sensor-readings/latest`)).status, 200);
  assert.equal((await fetch(`${base}/api/pump/on`, { method: 'POST', headers: own })).status, 409);
  assert.deepEqual(seen, [
    ['GET', '/api/sensor-readings/latest', undefined],
    ['POST', '/api/pump/on', 'secret'],
  ]);

  assert.equal((await fetch(`${base}/api/pump/on`, { method: 'POST' })).status, 403);
  assert.equal((await fetch(`${base}/api/pump/on`, { method: 'POST', headers: { ...own, Origin: 'http://evil.example' } })).status, 403);
  assert.equal((await fetch(`${base}/api/pump/on`)).status, 404);
  assert.equal((await fetch(`${base}/%2e%2e%2fserver.js`)).status, 404);
  assert.equal((await fetch(`${base}/..%2f.env.example`)).status, 404);
  assert.equal((await fetch(`${base}/`)).status, 200);
  assert.equal(seen.length, 2);
});

test('báo lỗi khi ESP32 chưa cấu hình hoặc mất kết nối', async (t) => {
  const a = createApp({ backendUrl: 'http://127.0.0.1:1', esp32Url: '' });
  const b = createApp({ backendUrl: 'http://127.0.0.1:1', esp32Url: 'http://127.0.0.1:1' });
  const [ua, ub] = [await listen(a), await listen(b)];
  t.after(() => { a.close(); b.close(); });
  assert.equal((await fetch(`${ua}/api/pump`)).status, 503);
  assert.equal((await fetch(`${ub}/api/pump`)).status, 502);
  assert.equal((await fetch(`${ub}/api/sensor-readings/latest`)).status, 502);
});

test('mô phỏng đúng giới hạn 30 giây và thời gian nghỉ', () => {
  let time = Date.parse('2026-11-25T05:00:00Z');
  const mock = createMock(() => time);
  const call = (method, path) => mock.handle(method, new URL(path, 'http://x'));
  assert.equal(call('POST', '/api/pump/on').status, 200);
  time += 31_000;
  assert.deepEqual(call('GET', '/api/pump').body, { pump: false, waterAvailable: true, mode: 'manual_off' });
  assert.equal(call('POST', '/api/pump/on').status, 409);
  time += 61_000;
  assert.equal(call('POST', '/api/pump/on').status, 200);
});
