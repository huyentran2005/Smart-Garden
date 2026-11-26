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
const ROUTES = {
  'GET /api/sensor-readings/latest': 'backend',
  'GET /api/pump': 'esp32',
  'POST /api/pump/on': 'esp32',
  'POST /api/pump/off': 'esp32',
  'POST /api/pump/auto': 'esp32',
};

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

async function forward(res, method, url, headers) {
  try {
    const upstream = await fetch(url, { method, headers, signal: AbortSignal.timeout(6000) });
    const body = Buffer.from(await upstream.arrayBuffer());
    res.writeHead(upstream.status, {
      'Content-Type': upstream.headers.get('content-type') ?? 'application/json',
      'Cache-Control': 'no-store',
    });
    res.end(body);
  } catch (error) {
    sendJson(res, 502, { error: 'upstream unreachable', detail: error.name });
  }
}

export function createApp({ backendUrl, esp32Url, pumpApiKey = '', demo = false }) {
  const mock = demo ? createMock() : null;

  return http.createServer(async (req, res) => {
    const url = new URL(req.url, 'http://local');
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('X-Frame-Options', 'DENY');

    if (url.pathname.startsWith('/api/')) {
      const target = ROUTES[`${req.method} ${url.pathname}`];
      if (!target) return sendJson(res, 404, { error: 'not found' });
      if (req.method === 'POST' && !isOwnPage(req)) return sendJson(res, 403, { error: 'forbidden' });
      if (mock) {
        const reply = mock.handle(req.method, url);
        return sendJson(res, reply.status, reply.body);
      }
      if (target === 'backend') {
        return forward(res, 'GET', new URL(url.pathname + url.search, backendUrl), {});
      }
      if (!esp32Url) return sendJson(res, 503, { error: 'esp32 not configured' });
      return forward(res, req.method, new URL(url.pathname, esp32Url),
        pumpApiKey ? { 'X-API-Key': pumpApiKey } : {});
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
    esp32Url: env.ESP32_URL || '',
    pumpApiKey: env.PUMP_API_KEY || '',
    demo,
  }).listen(port, host, () => {
    console.log(`Smart Garden: http://localhost:${port}${demo ? '  (dữ liệu giả lập)' : ''}`);
    if (!demo && !env.ESP32_URL) console.log('Chưa đặt ESP32_URL: phần điều khiển bơm sẽ không hoạt động.');
  });
}
