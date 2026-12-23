import http from 'node:http';
import https from 'node:https';
import { readFile } from 'node:fs/promises';
import { readFileSync, existsSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { createMock } from './mock.js';

const root = path.dirname(fileURLToPath(import.meta.url));
const publicDir = path.join(root, 'public');
const TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.svg': 'image/svg+xml',
};
// Chỉ chuyển tiếp đúng các API web dùng (kiểm tra với controller trong test/contract.test.js).
const SCHEDULES = '/api/gardens/{gardenId}/schedules';
export const ROUTES = [
  'POST /api/auth/register',
  'POST /api/auth/login',
  'POST /api/realtime/ticket',
  'GET /api/devices',
  'POST /api/devices',
  'GET /api/devices/provision',
  'POST /api/devices/provision',
  'POST /api/devices/{deviceId}/mqtt-password',
  'GET /api/gardens',
  'POST /api/gardens',
  'PUT /api/gardens/{gardenId}/device',
  'POST /api/gardens/{gardenId}/pump/on',
  'POST /api/gardens/{gardenId}/pump/off',
  'POST /api/gardens/{gardenId}/pump/auto',
  'GET /api/gardens/{gardenId}/commands/{commandId}',
  `GET ${SCHEDULES}`,
  `POST ${SCHEDULES}`,
  `DELETE ${SCHEDULES}`,
  `GET ${SCHEDULES}/next`,
  `POST ${SCHEDULES}/next/skip`,
  `PATCH ${SCHEDULES}/enabled`,
  `PUT ${SCHEDULES}/{id}`,
  `DELETE ${SCHEDULES}/{id}`,
  `PATCH ${SCHEDULES}/{id}/enabled`,
  `DELETE ${SCHEDULES}/{id}/skip`,
  'GET /api/devices/{deviceId}/statistics/sensors',
  'GET /api/devices/{deviceId}/statistics/watering',
  'GET /api/devices/{deviceId}/statistics/watering/runs',
  'GET /api/devices/{deviceId}/notifications',
  'POST /api/devices/{deviceId}/notifications/{id}/read',
  'POST /api/devices/{deviceId}/notifications/read-all',
  'GET /api/weather/forecast',
];
const PATTERNS = ROUTES.map((route) => new RegExp(
  `^${route.replaceAll('{id}', '\\d+').replaceAll('{gardenId}', '\\d+').replaceAll('{deviceId}', '[A-Za-z0-9_-]{1,32}').replaceAll('{commandId}', '[A-Za-z0-9._-]{1,64}')}$`));
const MAX_BODY = 10_000;

export function loadEnv(file) {
  if (!existsSync(file)) return {};
  const out = {};
  for (const line of readFileSync(file, 'utf8').replace(/^﻿/, '').split(/\r?\n/)) {
    const match = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*?)\s*$/);
    if (match) out[match[1]] = match[2].replace(/^(["'])(.*)\1$/, '$2');
  }
  return out;
}

function sendJson(res, status, body) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
  res.end(JSON.stringify(body));
}

// Chặn trang web lạ tự gửi lệnh bật bơm qua trình duyệt của người dùng.
function isOwnPage(req) {
  if (req.headers['x-requested-with'] !== 'smart-garden') return false;
  const origin = req.headers.origin;
  if (!origin) return true;
  try {
    return new URL(origin).host === req.headers.host;
  } catch {
    return false;
  }
}

async function readBody(req) {
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > MAX_BODY) return null;
    chunks.push(chunk);
  }
  return Buffer.concat(chunks);
}

// Token đăng nhập của người dùng được chuyển nguyên cho backend, web không giữ hay ghi lại nó.
const BEARER = /^Bearer [A-Za-z0-9._~+/-]{10,4000}$/;

async function forward(res, method, url, body, timeout, authorization) {
  try {
    const upstream = await fetch(url, {
      method,
      headers: {
        ...(body.length && { 'Content-Type': 'application/json' }),
        ...(authorization && BEARER.test(authorization) && { Authorization: authorization }),
      },
      body: body.length ? body : undefined,
      signal: AbortSignal.timeout(timeout),
    });
    const content = Buffer.from(await upstream.arrayBuffer());
    res.writeHead(upstream.status, {
      ...(content.length && { 'Content-Type': upstream.headers.get('content-type') ?? 'application/json' }),
      'Cache-Control': 'no-store',
    });
    res.end(content);
  } catch (error) {
    sendJson(res, 502, { code: 'BACKEND_UNREACHABLE', detail: 'Không kết nối được backend.' });
  }
}

// Lệnh bơm qua MQTT có thể chờ ESP32 trả lời vài chục giây nên cần chờ lâu hơn.
export function createApp({ backendUrl, demo = false, timeout = 30_000 }) {
  const mock = demo ? createMock() : null;

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url, 'http://local');
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('X-Frame-Options', 'DENY');

    if (url.pathname.startsWith('/api/')) {
      const route = `${req.method} ${url.pathname}`;
      if (!PATTERNS.some((p) => p.test(route))) return sendJson(res, 404, { detail: 'Không có API này.' });
      if (req.method !== 'GET' && !isOwnPage(req)) return sendJson(res, 403, { detail: 'Yêu cầu bị từ chối.' });
      const body = await readBody(req);
      if (body === null) return sendJson(res, 413, { detail: 'Dữ liệu gửi lên quá lớn.' });
      if (mock) {
        if (route === 'POST /api/realtime/ticket') return res.writeHead(204).end();
        let json = null;
        try { json = body.length ? JSON.parse(body) : null; } catch { return sendJson(res, 400, {}); }
        const reply = mock.handle(req.method, url, json, req.headers.authorization ?? '');
        if (reply.status === 204) return res.writeHead(204).end();
        if (reply.body === null) return res.writeHead(reply.status).end();
        return sendJson(res, reply.status, reply.body);
      }
      return forward(res, req.method, new URL(url.pathname + url.search, backendUrl), body, timeout, req.headers.authorization);
    }

    if (req.method !== 'GET' && req.method !== 'HEAD') return sendJson(res, 405, { error: 'method not allowed' });
    try {
      const relative = url.pathname === '/' ? 'index.html' : decodeURIComponent(url.pathname).slice(1);
      const file = path.resolve(publicDir, relative);
      if (!file.startsWith(publicDir + path.sep)) throw new Error('outside public');
      const content = await readFile(file);
      res.writeHead(200, {
        'Content-Type': TYPES[path.extname(file)] ?? 'application/octet-stream',
        'Cache-Control': 'no-cache',
      });
      res.end(content);
    } catch {
      sendJson(res, 404, { error: 'not found' });
    }
  });
  server.on('upgrade', (req, socket, head) => {
    const reject = (status) => socket.end(`HTTP/1.1 ${status}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n`);
    const url = new URL(req.url, 'http://local');
    if (mock || url.pathname !== '/ws/dashboard') return reject('404 Not Found');
    if (req.headers.origin !== `http://${req.headers.host}` && req.headers.origin !== `https://${req.headers.host}`) {
      return reject('403 Forbidden');
    }
    const target = new URL(url.pathname + url.search, backendUrl);
    const upstream = (target.protocol === 'https:' ? https : http).request(target, {
      headers: {
        Host: req.headers.host,
        Origin: `${target.protocol}//${req.headers.host}`,
        Connection: 'Upgrade',
        Upgrade: 'websocket',
        'Sec-WebSocket-Key': req.headers['sec-websocket-key'] ?? '',
        'Sec-WebSocket-Version': req.headers['sec-websocket-version'] ?? '',
      },
    });
    socket.on('error', () => upstream.destroy());
    socket.on('close', () => upstream.destroy());
    upstream.setTimeout(timeout, () => upstream.destroy());
    upstream.on('error', () => reject('502 Bad Gateway'));
    upstream.on('response', (response) => {
      response.resume();
      reject(response.statusCode === 401 ? '401 Unauthorized' : '502 Bad Gateway');
    });
    upstream.on('upgrade', (response, backend, first) => {
      backend.setTimeout(0);
      backend.on('error', () => socket.destroy());
      backend.on('close', () => socket.destroy());
      socket.on('close', () => backend.destroy());
      socket.write(`HTTP/1.1 101 Switching Protocols\r\n${response.rawHeaders.flatMap((value, i) =>
        i % 2 === 0 ? [`${value}: ${response.rawHeaders[i + 1]}\r\n`] : []).join('')}\r\n`);
      if (first.length) socket.write(first);
      if (head.length) backend.write(head);
      backend.pipe(socket).pipe(backend);
    });
    upstream.end();
  });
  return server;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const env = { ...loadEnv(path.join(root, '.env')), ...process.env };
  const demo = process.argv.includes('--demo');
  const port = Number(env.PORT) || 5173;
  const host = env.HOST || '127.0.0.1';
  createApp({
    backendUrl: env.BACKEND_URL || 'http://localhost:8081',
    demo,
  }).listen(port, host, () => {
    console.log(`Smart Garden: http://${host === '0.0.0.0' ? '127.0.0.1' : host}:${port}${demo ? '  (dữ liệu giả lập)' : ''}`);
  });
}
