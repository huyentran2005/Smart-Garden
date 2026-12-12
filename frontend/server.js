import http from 'node:http';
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
// Chỉ chuyển tiếp đúng các API trong docs/backend-api.md.
export const ROUTES = [
  'GET /api/sensor-readings/latest',
  'GET /api/pump/status',
  'POST /api/pump/on',
  'POST /api/pump/off',
  'POST /api/pump/auto',
  'GET /api/schedules',
  'POST /api/schedules',
  'DELETE /api/schedules',
  'GET /api/schedules/next',
  'POST /api/schedules/next/skip',
  'PATCH /api/schedules/enabled',
  'PUT /api/schedules/{id}',
  'DELETE /api/schedules/{id}',
  'PATCH /api/schedules/{id}/enabled',
  'DELETE /api/schedules/{id}/skip',
  'GET /api/statistics/sensors',
  'GET /api/statistics/watering',
  'GET /api/statistics/watering/runs',
  'GET /api/weather/forecast',
  'GET /api/notifications',
  'POST /api/notifications/{id}/read',
  'POST /api/notifications/read-all',
];
// API theo docs/multi-device.md. Backend chưa có controller cho các đường dẫn này.
export const PLANNED_ROUTES = [
  'GET /api/devices',
  'GET /api/devices/{deviceId}/sensor-readings/latest',
  'GET /api/devices/{deviceId}/pump/status',
  'POST /api/devices/{deviceId}/pump/on',
  'POST /api/devices/{deviceId}/pump/off',
  'POST /api/devices/{deviceId}/pump/auto',
  'GET /api/devices/{deviceId}/commands/{commandId}',
];
const PATTERNS = [...ROUTES, ...PLANNED_ROUTES].map((route) => new RegExp(
  `^${route.replace('{id}', '\\d+').replace('{deviceId}', '[A-Za-z0-9_-]{1,32}').replace('{commandId}', '[A-Za-z0-9._-]{1,64}')}$`));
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

async function forward(res, method, url, body, timeout) {
  try {
    const upstream = await fetch(url, {
      method,
      headers: body.length ? { 'Content-Type': 'application/json' } : {},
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

// Một lệnh bơm khiến backend gọi ESP32 vài lần nên cần chờ lâu hơn.
export function createApp({ backendUrl, demo = false, timeout = 30_000 }) {
  const mock = demo ? createMock() : null;

  return http.createServer(async (req, res) => {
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
        let json = null;
        try { json = body.length ? JSON.parse(body) : null; } catch { return sendJson(res, 400, {}); }
        const reply = mock.handle(req.method, url, json);
        if (reply.status === 204) return res.writeHead(204).end();
        return sendJson(res, reply.status, reply.body);
      }
      return forward(res, req.method, new URL(url.pathname + url.search, backendUrl), body, timeout);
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
    console.log(`Smart Garden: http://localhost:${port}${demo ? '  (dữ liệu giả lập)' : ''}`);
  });
}
