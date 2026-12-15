// Giả lập backend (đăng nhập JWT, ESP32, khu vườn, bơm theo khu) để làm giao diện khi chưa có hệ thống thật.
// Chỉ chạy với `npm run demo`. Đây không phải backend của nhóm. Dữ liệu mất khi tắt demo.
// Tài khoản mẫu: demo@example.com / demo12345
import { createScope } from './mock-scope.js';

const MAX_RUN = 900;
const COOLDOWN = 60;
const DAY = 86_400_000;
const TOKEN_SECONDS = 3600;
const DEVICE_ID = /^[A-Za-z0-9_-]{1,32}$/;

export function createMock(now = () => Date.now()) {
  const iso = (t) => new Date(t).toISOString();
  const round = (v) => Math.round(v * 10) / 10;
  const wave = (t, offset) => Math.sin((((t + 7 * 3600_000) % DAY) / 3600_000 - offset) / 24 * 2 * Math.PI);
  const ok = (body, status = 200) => ({ status, body });
  const problem = (status, code, detail) => ({ status, body: { status, code, detail } });

  const users = [{ id: 1, email: 'demo@example.com', password: 'demo12345' }];
  const tokens = new Map(); // token -> { userId, expiresAt }
  let devices = [
    { deviceId: 'ESP32-A4F00F658C48', displayName: 'Chậu ban công', ownerId: 1, createdAt: now() - 9 * DAY, offset: 0, online: true },
    { deviceId: 'ESP32-B8D61A3F2C10', displayName: 'Luống sau nhà', ownerId: 1, createdAt: now() - 8 * DAY, offset: 6, online: true },
    { deviceId: 'ESP32-24A1604E9B7C', displayName: 'Nhà kính nhỏ', ownerId: 1, createdAt: now() - 7 * DAY, offset: -8, online: false },
    { deviceId: 'vuon-het-nuoc', displayName: 'Chậu thử hết nước', ownerId: 1, createdAt: now() - 2 * DAY, offset: 3, online: true },
  ];
  const gardens = [
    { id: 1, ownerId: 1, name: 'Ban công', createdAt: now() - 9 * DAY, deviceId: 'ESP32-A4F00F658C48' },
    { id: 2, ownerId: 1, name: 'Luống rau', createdAt: now() - 8 * DAY, deviceId: 'ESP32-B8D61A3F2C10' },
    { id: 3, ownerId: 1, name: 'Nhà kính', createdAt: now() - 7 * DAY, deviceId: 'ESP32-24A1604E9B7C' },
  ];
  let nextUser = 2;
  let nextGarden = 4;
  let commandNo = 0;
  const scopes = new Map();
  const pumps = new Map();
  const commands = new Map();
  const scope = (deviceId) => {
    if (!scopes.has(deviceId)) scopes.set(deviceId, createScope(now));
    return scopes.get(deviceId);
  };
  const call = (deviceId, method, path, body) => scope(deviceId).handle(method, new URL(path, 'http://x'), body);

  // ---- ESP32 giả ----
  const hasWater = (id) => !id.toLowerCase().includes('het-nuoc');
  function devicePump(id) {
    if (!pumps.has(id)) pumps.set(id, { on: false, mode: 'automatic', stopReason: 'BOOT', startedAt: 0, duration: 0, stoppedAt: -Infinity });
    const p = pumps.get(id);
    if (p.on && now() - p.startedAt >= p.duration * 1000) {
      scope(id).addRun('MANUAL', p.startedAt, p.startedAt + p.duration * 1000, 'DURATION_REACHED');
      Object.assign(p, { on: false, stopReason: 'DURATION_REACHED', stoppedAt: p.startedAt + p.duration * 1000, mode: 'automatic' });
    }
    return p;
  }
  function sample(device) {
    const t = now() + device.offset * 3600_000;
    return {
      temperature: round(27 + 4 * wave(t, 8)),
      airHumidity: round(70 - 14 * wave(t, 8)),
      soil: round(42 + 8 * wave(t, 2) - device.offset * 1.5),
      light: Math.round(Math.max(0, wave(t, 6)) * 9000),
    };
  }
  const reading = (device) => ({
    recordedAt: iso(now() - (device.online ? 5000 : 3 * 3600_000)), ...sample(device),
    pumpStatus: devicePump(device.deviceId).on ? 1 : 0, waterStatus: hasWater(device.deviceId) ? 1 : 0,
  });
  function pumpBody(device) {
    const p = devicePump(device.deviceId);
    const remaining = p.on ? Math.max(0, Math.round(p.duration - (now() - p.startedAt) / 1000)) : null;
    const running = device.online ? p.on : null;
    return {
      deviceId: device.deviceId, deviceReachable: device.online, pumpRunning: device.online ? p.on : null,
      waterAvailable: device.online ? hasWater(device.deviceId) : null, mode: device.online ? p.mode : null,
      stopReason: device.online ? p.stopReason : null, remainingSeconds: remaining,
      lastStatusReceivedAt: iso(now() - (device.online ? 3000 : 3 * 3600_000)),
      activeRun: p.on ? {
        id: 1, source: 'MANUAL', startedAt: iso(p.startedAt), requestedDurationSeconds: p.duration, untilStopped: false,
        autoStopAt: iso(p.startedAt + p.duration * 1000), remainingSeconds: remaining,
      } : null,
      message: device.online ? null : 'Chưa nhận được trạng thái mới từ ESP32.',
      pump: running,
    };
  }

  function execute(device, action, seconds) {
    const p = devicePump(device.deviceId);
    let code = 'OK';
    if (!device.online) code = null;
    else if (action === 'pump_on') {
      if (p.on) code = 'PUMP_ALREADY_RUNNING';
      else if (!hasWater(device.deviceId)) code = 'WATER_EMPTY';
      else if (now() - p.stoppedAt < COOLDOWN * 1000) code = 'COOLING_DOWN';
      else Object.assign(p, { on: true, mode: 'manual_on', stopReason: 'NONE', startedAt: now(), duration: seconds ?? MAX_RUN });
    } else if (action === 'pump_off') {
      if (p.on) {
        scope(device.deviceId).addRun('MANUAL', p.startedAt, now(), 'MANUAL_STOP');
        Object.assign(p, { on: false, stoppedAt: now() });
      }
      Object.assign(p, { mode: 'manual_off', stopReason: 'MANUAL_OFF' });
    } else p.mode = 'automatic';
    return code;
  }

  function commandBody(id) {
    const c = commands.get(id);
    const age = now() - c.at;
    const state = c.code === null ? (age < 3000 ? 'PUBLISHED' : 'TIMEOUT_UNKNOWN')
      : age < 800 ? 'PENDING' : age < 1800 ? 'PUBLISHED' : c.code === 'OK' ? 'ACCEPTED' : 'REJECTED';
    const done = state === 'ACCEPTED' || state === 'REJECTED';
    return {
      deviceId: c.deviceId, commandId: id, action: c.action, durationSeconds: c.seconds, state, createdAt: iso(c.at),
      expiresAt: iso(c.at + 25_000), attempts: 1, acknowledgedAt: done ? iso(c.at + 1800) : null,
      code: done ? c.code : null, message: null, pump: done ? c.pump : null, waterAvailable: done ? c.water : null, mode: done ? c.mode : null,
    };
  }

  // ---- Tài khoản ----
  function auth(method, path, body) {
    if (method !== 'POST') return null;
    const email = typeof body?.email === 'string' ? body.email.trim().toLowerCase() : '';
    const password = body?.password;
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || typeof password !== 'string' || password.length < 8 || password.length > 72) {
      return problem(400, 'VALIDATION_ERROR', 'Email hoặc mật khẩu không hợp lệ.');
    }
    let user = users.find((u) => u.email === email);
    if (path === '/api/auth/register') {
      if (user) return problem(409, 'EMAIL_ALREADY_REGISTERED', 'Email is already registered');
      user = { id: nextUser++, email, password };
      users.push(user);
    } else if (!user || user.password !== password) return problem(401, 'INVALID_CREDENTIALS', 'Invalid email or password');
    const accessToken = `mock.${user.id}.${Math.random().toString(36).slice(2)}${Math.random().toString(36).slice(2)}`;
    tokens.set(accessToken, { userId: user.id, expiresAt: now() + TOKEN_SECONDS * 1000 });
    return ok({ userId: user.id, email: user.email, accessToken, tokenType: 'Bearer', expiresIn: TOKEN_SECONDS }, path === '/api/auth/register' ? 201 : 200);
  }

  const owned = (userId, id) => devices.find((d) => d.deviceId === id && d.ownerId === userId);
  const gardenOf = (userId, id) => gardens.find((g) => g.id === Number(id) && g.ownerId === userId);
  const deviceMissing = () => problem(404, 'DEVICE_NOT_FOUND', 'Device is not registered');

  function snapshot(g) {
    const base = { id: g.id, name: g.name, createdAt: iso(g.createdAt), deviceId: g.deviceId, latestReading: null, pump: null, nextWatering: null };
    if (!g.deviceId) return base;
    const device = devices.find((d) => d.deviceId === g.deviceId);
    const next = call(g.deviceId, 'GET', '/api/schedules/next');
    return { ...base, latestReading: reading(device), pump: pumpBody(device), nextWatering: next.status === 200 ? next.body : null };
  }

  function gardenRoute(user, method, path, url, body) {
    if (path === '/api/gardens') {
      if (method === 'GET') return ok(gardens.filter((g) => g.ownerId === user).map(snapshot));
      if (method === 'POST') {
        const name = typeof body?.name === 'string' ? body.name.trim() : '';
        if (!name || name.length > 100) return problem(400, 'VALIDATION_ERROR', 'Tên khu không hợp lệ.');
        const g = { id: nextGarden++, ownerId: user, name, createdAt: now(), deviceId: null };
        gardens.push(g);
        return ok(snapshot(g), 201);
      }
      return null;
    }
    const m = path.match(/^\/api\/gardens\/(\d+)(\/.*)?$/);
    if (!m) return null;
    const g = gardenOf(user, m[1]);
    if (!g) return problem(404, 'GARDEN_NOT_FOUND', 'Garden not found');
    const rest = m[2] ?? '';
    if (rest === '' && method === 'GET') return ok(snapshot(g));
    if (rest === '/device' && method === 'PUT') {
      const device = typeof body?.deviceId === 'string' && DEVICE_ID.test(body.deviceId) ? owned(user, body.deviceId) : null;
      if (!device) return deviceMissing();
      if (g.deviceId === device.deviceId) return { status: 204 };
      if (g.deviceId) return problem(409, 'GARDEN_ALREADY_HAS_DEVICE', 'Garden already has an ESP32');
      const other = gardens.find((x) => x.deviceId === device.deviceId);
      if (other) {
        if (devicePump(device.deviceId).on) return problem(409, 'DEVICE_WATERING_IN_PROGRESS', 'Wait for the pump and pending commands to stop before moving the ESP32');
        other.deviceId = null;
        scopes.delete(device.deviceId);
      }
      g.deviceId = device.deviceId;
      return { status: 204 };
    }
    if (!g.deviceId) return problem(409, 'GARDEN_DEVICE_REQUIRED', 'Assign an ESP32 first');
    const device = devices.find((d) => d.deviceId === g.deviceId);
    const pump = rest.match(/^\/pump\/(on|off|auto)$/);
    if (pump && method === 'POST') {
      const seconds = pump[1] === 'on' ? body?.durationSeconds ?? null : null;
      if (seconds !== null && !(Number.isInteger(seconds) && seconds >= 1 && seconds <= MAX_RUN)) return problem(400, 'INVALID_DURATION', `Duration must be 1–${MAX_RUN} seconds`);
      const busy = [...commands.keys()].some((id) => commands.get(id).deviceId === device.deviceId && ['PENDING', 'PUBLISHED'].includes(commandBody(id).state));
      if (busy) return problem(409, 'COMMAND_IN_PROGRESS', 'A pump command is still pending');
      const action = `pump_${pump[1]}`;
      const code = execute(device, action, seconds);
      const p = devicePump(device.deviceId);
      const id = `cmd-${++commandNo}`;
      commands.set(id, { deviceId: device.deviceId, action, seconds, code, at: now(), pump: p.on, water: hasWater(device.deviceId), mode: p.mode });
      return ok(commandBody(id), 202);
    }
    const cmd = rest.match(/^\/commands\/([A-Za-z0-9._-]+)$/);
    if (cmd && method === 'GET') {
      if (!commands.has(cmd[1]) || commands.get(cmd[1]).deviceId !== g.deviceId) return problem(404, 'COMMAND_NOT_FOUND', 'Command not found');
      return ok(commandBody(cmd[1]));
    }
    const schedules = path.match(/^\/api\/gardens\/\d+\/schedules(\/.*)?$/);
    if (schedules) return call(g.deviceId, method, `/api/schedules${schedules[1] ?? ''}${url.search}`, body);
    return null;
  }

  function handle(method, url, body, authorization = '') {
    const path = url.pathname;
    if (path.startsWith('/api/auth/')) return auth(method, path, body) ?? { status: 404, body: { detail: 'Không có API này.' } };
    if (path === '/api/weather/forecast') return call('weather', 'GET', '/api/weather/forecast');
    const token = tokens.get(authorization.replace(/^Bearer /, ''));
    if (!token || token.expiresAt <= now()) return { status: 401, body: null };
    const user = token.userId;

    if (path === '/api/devices') {
      if (method === 'GET') return ok(devices.filter((d) => d.ownerId === user).sort((a, b) => a.deviceId.localeCompare(b.deviceId))
        .map((d) => ({ deviceId: d.deviceId, displayName: d.displayName, createdAt: iso(d.createdAt) })));
      if (method === 'POST') {
        const name = typeof body?.displayName === 'string' ? body.displayName.trim() : '';
        if (!DEVICE_ID.test(body?.deviceId ?? '')) return problem(400, 'INVALID_DEVICE_ID', 'Use 1–32 letters, digits, hyphens or underscores');
        if (!name || name.length > 100) return problem(400, 'VALIDATION_ERROR', 'Tên gọi không hợp lệ.');
        if (devices.some((d) => d.deviceId === body.deviceId)) return problem(409, 'DEVICE_ALREADY_REGISTERED', 'Mã ESP32 này đã được đăng ký.');
        const device = { deviceId: body.deviceId, displayName: name, ownerId: user, createdAt: now(), offset: [...body.deviceId].reduce((a, c) => a + c.charCodeAt(0), 0) % 12 - 4, online: true };
        devices.push(device);
        return ok({ deviceId: device.deviceId, displayName: name, createdAt: iso(device.createdAt) }, 201);
      }
      return null;
    }
    const scoped = path.match(/^\/api\/devices\/([A-Za-z0-9_-]{1,32})\/((?:statistics|notifications)(?:\/.*)?)$/);
    if (scoped) {
      if (!owned(user, scoped[1])) return deviceMissing();
      return call(scoped[1], method, `/api/${scoped[2]}${url.search}`, body);
    }
    return gardenRoute(user, method, path, url, body) ?? { status: 404, body: { detail: 'Không có API này.' } };
  }

  return { handle, tokens };
}
