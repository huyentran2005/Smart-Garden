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
    seen.push([req.method, req.url, body, req.headers.authorization]);
    if (req.method === 'DELETE') return res.writeHead(204).end();
    res.writeHead(409, { 'Content-Type': 'application/problem+json' });
    res.end('{"code":"WATER_EMPTY"}');
  });
  const app = createApp({ backendUrl: await listen(upstream) });
  const base = await listen(app);
  t.after(() => { app.close(); upstream.close(); });

  const bearer = 'Bearer abc.def.ghi-1234567890';
  const on = await fetch(`${base}/api/gardens/7/pump/on`, { method: 'POST', headers: { ...own, Authorization: bearer }, body: '{"durationSeconds":60}' });
  assert.equal(on.status, 409);
  assert.equal(on.headers.get('content-type'), 'application/problem+json');
  assert.equal((await fetch(`${base}/api/gardens/7/schedules/3/skip?date=2026-11-29`, { method: 'DELETE', headers: own })).status, 204);
  assert.deepEqual(seen.map((s) => s.slice(0, 3)), [
    ['POST', '/api/gardens/7/pump/on', '{"durationSeconds":60}'],
    ['DELETE', '/api/gardens/7/schedules/3/skip?date=2026-11-29', ''],
  ]);
  // Token của người dùng được chuyển cho backend; lệnh không có token thì không thêm gì.
  assert.equal(seen[0][3], bearer);
  assert.equal(seen[1][3], undefined);
  await fetch(`${base}/api/devices`, { headers: { Authorization: 'Basic abc' } });
  assert.equal(seen[2][3], undefined);
  seen.length = 2;

  for (const method of ['POST', 'PATCH', 'PUT', 'DELETE']) {
    const path = method === 'POST' ? '/api/gardens/7/pump/on' : method === 'PATCH' ? '/api/gardens/7/schedules/enabled' : '/api/gardens/7/schedules/1';
    assert.equal((await fetch(base + path, { method })).status, 403, method);
  }
  assert.equal((await fetch(`${base}/api/gardens/7/pump/on`, { method: 'POST', headers: { ...own, Origin: 'http://evil.example' } })).status, 403);
  assert.equal((await fetch(`${base}/api/actuator`)).status, 404);
  assert.equal((await fetch(`${base}/api/pump/status`)).status, 404); // API cũ không đi qua web nữa
  assert.equal((await fetch(`${base}/api/gardens/7/schedules`, { method: 'POST', headers: own, body: 'x'.repeat(20_000) })).status, 413);
  assert.equal((await fetch(`${base}/..%2f.env.example`)).status, 404);
  assert.equal(seen.length, 2);
});

test('báo lỗi khi backend không chạy', async (t) => {
  const app = createApp({ backendUrl: 'http://127.0.0.1:1' });
  const base = await listen(app);
  t.after(() => app.close());
  const response = await fetch(`${base}/api/devices`);
  assert.equal(response.status, 502);
  assert.equal((await response.json()).code, 'BACKEND_UNREACHABLE');
});

test('WebSocket chỉ chuyển tiếp dashboard cùng origin và giữ lại frame đầu', { timeout: 5000 }, async (t) => {
  const upstream = http.createServer();
  const payload = '{"type":"ready"}';
  upstream.on('upgrade', (req, socket) => {
    t.after(() => socket.destroy());
    assert.equal(req.url, '/ws/dashboard?ticket=test');
    socket.write(Buffer.concat([
      Buffer.from('HTTP/1.1 101 Switching Protocols\r\nConnection: Upgrade\r\nUpgrade: websocket\r\n\r\n'),
      Buffer.from([0x81, payload.length]),
      Buffer.from(payload),
    ]));
  });
  const app = createApp({ backendUrl: await listen(upstream) });
  const base = await listen(app);
  t.after(() => { app.close(); upstream.close(); });

  function handshake(origin) {
    return new Promise((resolve, reject) => {
      const request = http.get(base + '/ws/dashboard?ticket=test', {
        headers: { Origin: origin, Connection: 'Upgrade', Upgrade: 'websocket' },
      });
      request.on('error', reject);
      request.on('response', (response) => {
        response.resume();
        resolve({ status: response.statusCode });
      });
      request.on('upgrade', (response, socket, head) => {
        t.after(() => socket.destroy());
        let frame = head;
        function finish() {
          if (frame.length < payload.length + 2) return;
          socket.pause();
          resolve({ status: response.statusCode, payload: frame.subarray(2).toString() });
        }
        socket.on('data', (chunk) => {
          frame = Buffer.concat([frame, chunk]);
          finish();
        });
        finish();
      });
    });
  }

  assert.deepEqual(await handshake('http://other.example'), { status: 403 });
  assert.deepEqual(await handshake(base), { status: 101, payload });
});

test('giả lập: cần đăng nhập, khu chỉ điều khiển được khi đã gán ESP32, lệnh đi qua các trạng thái', () => {
  let time = Date.parse('2026-11-28T05:00:00Z');
  const mock = createMock(() => time);
  const raw = (method, path, body, auth = '') => mock.handle(method, new URL(path, 'http://x'), body, auth);
  assert.equal(raw('GET', '/api/gardens').status, 401);
  assert.equal(raw('POST', '/api/auth/login', { email: 'demo@example.com', password: 'sai-mat-khau' }).body.code, 'INVALID_CREDENTIALS');
  assert.equal(raw('POST', '/api/auth/register', { email: 'demo@example.com', password: 'abcdefgh' }).body.code, 'EMAIL_ALREADY_REGISTERED');
  const reg = raw('POST', '/api/auth/register', { email: 'moi@example.com', password: 'abcdefgh' });
  assert.equal(reg.status, 201);
  const call = (method, path, body) => raw(method, path, body, `Bearer ${reg.body.accessToken}`);
  assert.deepEqual(call('GET', '/api/gardens').body, []);
  assert.equal(call('POST', '/api/devices', { deviceId: 'ESP32-A4F00F658C48', displayName: 'x' }).body.code, 'DEVICE_ALREADY_REGISTERED');
  assert.equal(call('POST', '/api/devices', { deviceId: 'vuon-01', displayName: 'Chậu' }).status, 201);
  const garden = call('POST', '/api/gardens', { name: 'Ban công' }).body;
  assert.equal(call('POST', `/api/gardens/${garden.id}/pump/on`, {}).body.code, 'GARDEN_DEVICE_REQUIRED');
  assert.equal(call('PUT', `/api/gardens/${garden.id}/device`, { deviceId: 'ESP32-A4F00F658C48' }).status, 404);
  assert.equal(call('PUT', `/api/gardens/${garden.id}/device`, { deviceId: 'vuon-01' }).status, 204);
  const sent = call('POST', `/api/gardens/${garden.id}/pump/on`, { durationSeconds: 60 });
  assert.equal(sent.status, 202);
  assert.equal(sent.body.state, 'PENDING');
  assert.equal(call('POST', `/api/gardens/${garden.id}/pump/off`).body.code, 'COMMAND_IN_PROGRESS');
  time += 3000;
  assert.equal(call('GET', `/api/gardens/${garden.id}/commands/${sent.body.commandId}`).body.state, 'ACCEPTED');
  assert.equal(call('GET', '/api/gardens').body[0].pump.pumpRunning, true);
  time += 61_000;
  assert.equal(call('GET', '/api/gardens').body[0].pump.pumpRunning, false);
  const again = call('POST', `/api/gardens/${garden.id}/pump/on`, {});
  time += 3000;
  assert.equal(call('GET', `/api/gardens/${garden.id}/commands/${again.body.commandId}`).body.code, 'COOLING_DOWN');
  // Người khác không thấy khu của demo.
  assert.equal(call('GET', '/api/gardens/1').status, 404);
});
