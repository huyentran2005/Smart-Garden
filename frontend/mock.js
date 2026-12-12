// Giả lập backend (theo docs/backend-api.md) để làm giao diện khi chưa có hệ thống thật.
// Chỉ chạy với `npm run demo`. Đây không phải backend của nhóm.
const MAX_RUN = 900;
const COOLDOWN = 60;
const DAY = 86_400_000;
const ZONE_OFFSET = 7 * 3600_000; // Việt Nam, UTC+7

export function createMock(now = () => Date.now()) {
  const pump = { on: false, mode: 'automatic', water: true, stoppedAt: -Infinity, run: null };
  let schedules = [];
  let nextId = 1;
  const runs = [];
  const notifications = [];
  const iso = (t) => new Date(t).toISOString();
  const localDate = (t) => new Date(t + ZONE_OFFSET).toISOString().slice(0, 10);
  const startOf = (date) => Date.parse(`${date}T00:00:00Z`) - ZONE_OFFSET;
  const round = (v) => Math.round(v * 10) / 10;
  const wave = (t, offset) => Math.sin((((t + ZONE_OFFSET) % DAY) / 3600_000 - offset) / 24 * 2 * Math.PI);
  const sample = (t) => ({
    temperature: round(27 + 4 * wave(t, 8)),
    airHumidity: round(70 - 14 * wave(t, 8)),
    soil: round(42 + 8 * wave(t, 2)),
    light: Math.round(Math.max(0, wave(t, 6)) * 9000),
  });
  const ok = (body) => ({ status: 200, body });
  const empty = { status: 204 };
  const problem = (status, code, detail) => ({ status, body: { status, code, detail } });

  for (let back = 1; back <= 6; back++) {
    const startedAt = now() - back * DAY;
    runs.push({ logId: back, source: back % 2 ? 'SCHEDULE' : 'MANUAL', status: 'FINISHED', startedAt: iso(startedAt),
      endedAt: iso(startedAt + 60_000), durationSeconds: 60, stopReason: 'DURATION_REACHED', scheduleId: null, estimated: false, message: null });
  }
  notifications.push({ id: 1, type: 'SOIL_MOISTURE_LOW', message: 'Độ ẩm đất đang thấp. Bạn nên tưới cây.', createdAt: iso(now() - 3600_000), read: false });

  function finish(reason, at) {
    const run = pump.run;
    if (run) {
      const entry = runs.find((r) => r.logId === run.id);
      Object.assign(entry, { status: 'FINISHED', endedAt: iso(at), durationSeconds: Math.round((at - run.startedAt) / 1000), stopReason: reason });
      pump.mode = run.restore;
      pump.run = null;
    }
    if (pump.on) pump.stoppedAt = at;
    pump.on = false;
  }

  function advance() {
    const run = pump.run;
    if (!run) return;
    const deadline = run.startedAt + (run.requested ?? MAX_RUN) * 1000;
    if (now() >= deadline) finish(run.requested ? 'DURATION_REACHED' : 'MAX_RUN_TIME', deadline);
  }

  function status() {
    const run = pump.run;
    const deadline = run && run.startedAt + (run.requested ?? MAX_RUN) * 1000;
    return {
      deviceReachable: true, pumpRunning: pump.on, waterAvailable: pump.water, mode: pump.mode, message: null,
      activeRun: run && {
        id: run.id, source: 'MANUAL', startedAt: iso(run.startedAt), requestedDurationSeconds: run.requested,
        untilStopped: run.requested === null, autoStopAt: iso(deadline), remainingSeconds: Math.max(0, Math.floor((deadline - now()) / 1000)),
      },
    };
  }

  // Lượt sắp tới của một lịch, tính cả ngày đã bỏ qua.
  function occurrence(s) {
    for (let i = 0; i <= 28; i++) {
      const date = localDate(now() + i * DAY);
      const day = new Date(`${date}T00:00:00Z`).getUTCDay() || 7;
      const at = startOf(date) + (Number(s.startTime.slice(0, 2)) * 3600 + Number(s.startTime.slice(3, 5)) * 60) * 1000;
      if (day === s.dayOfWeek && at > now() && !s.skippedDates.includes(date)) return { at, date };
    }
    return null;
  }
  const next = () => schedules.filter((s) => s.enabled)
    .map((s) => ({ s, ...occurrence(s) })).sort((a, b) => a.at - b.at)[0];
  const nextBody = ({ s, at }) => ({ scheduleId: s.id, startsAt: iso(at), dayOfWeek: s.dayOfWeek, startTime: s.startTime, durationSeconds: s.durationSeconds });
  const sorted = () => [...schedules].sort((a, b) => a.dayOfWeek - b.dayOfWeek || a.startTime.localeCompare(b.startTime));

  function invalid(s, excludeId) {
    if (!(s.durationSeconds >= 1 && s.durationSeconds <= MAX_RUN)) return problem(400, 'INVALID_DURATION', `durationSeconds phải từ 1 đến ${MAX_RUN} giây.`);
    const seconds = (t) => Number(t.slice(0, 2)) * 3600 + Number(t.slice(3, 5)) * 60;
    const clash = schedules.find((o) => {
      if (o.id === excludeId || o.dayOfWeek !== s.dayOfWeek) return false;
      const first = seconds(s.startTime) <= seconds(o.startTime) ? s.durationSeconds : o.durationSeconds;
      return Math.abs(seconds(s.startTime) - seconds(o.startTime)) < first + COOLDOWN;
    });
    return clash ? problem(409, 'SCHEDULE_CONFLICT', 'Khung giờ trùng hoặc quá sát một lịch khác.') : null;
  }

  function dates(url) {
    const from = url.searchParams.get('from');
    const to = url.searchParams.get('to');
    const count = Math.round((startOf(to) - startOf(from)) / DAY) + 1;
    if (!(count >= 1)) return { error: problem(400, 'INVALID_RANGE', 'Ngày kết thúc (to) phải sau hoặc bằng ngày bắt đầu (from).') };
    if (count > 31) return { error: problem(400, 'RANGE_TOO_LARGE', 'Chỉ được chọn tối đa 31 ngày mỗi lần.') };
    return { from, to, count, start: startOf(from), end: startOf(to) + DAY };
  }

  function sensorStats(url) {
    const d = dates(url);
    if (d.error) return d.error;
    const granularity = d.count <= 3 ? 'HOUR' : 'DAY';
    const step = granularity === 'HOUR' ? 3600_000 : DAY;
    const series = [];
    for (let t = d.start; t < d.end && t <= now(); t += step) {
      const s = sample(granularity === 'HOUR' ? t : t + 14 * 3600_000);
      // Dao động nhẹ theo ngày để biểu đồ chạy thử không thành một đường thẳng.
      const wave = granularity === 'DAY' ? Math.sin(t / DAY * 1.7) : 0;
      series.push({
        time: iso(t), temperature: round(s.temperature + wave * 2), airHumidity: round(s.airHumidity - wave * 6),
        soil: round(s.soil + wave * 4), light: Math.max(0, Math.round(s.light * (1 + wave * 0.2))), samples: step / 20_000,
      });
    }
    const summary = Object.fromEntries(['temperature', 'airHumidity', 'soil', 'light'].map((k) => {
      const v = series.map((p) => p[k]);
      return [k, v.length ? { min: Math.min(...v), avg: round(v.reduce((a, b) => a + b, 0) / v.length), max: Math.max(...v) } : { min: null, avg: null, max: null }];
    }));
    return ok({ from: d.from, to: d.to, timezone: 'Asia/Ho_Chi_Minh', granularity, sampleCount: series.reduce((a, p) => a + p.samples, 0), summary, series });
  }

  const inRange = (url, d) => runs.filter((r) => {
    const t = Date.parse(r.startedAt);
    return t >= d.start && t < d.end && (url.searchParams.get('includeAttempts') === 'true' || ['RUNNING', 'FINISHED'].includes(r.status));
  }).sort((a, b) => Date.parse(b.startedAt) - Date.parse(a.startedAt));

  function wateringStats(url) {
    const d = dates(url);
    if (d.error) return d.error;
    const list = inRange({ searchParams: new URLSearchParams() }, d);
    const total = (items) => items.reduce((a, r) => a + r.durationSeconds, 0);
    const bySource = (items) => ['SCHEDULE', 'MANUAL', 'AUTO'].map((source) => {
      const mine = items.filter((r) => r.source === source);
      return { source, count: mine.length, totalSeconds: total(mine) };
    }).filter((s) => s.count);
    const byDay = Array.from({ length: d.count }, (_, i) => {
      const date = localDate(d.start + i * DAY);
      const items = list.filter((r) => localDate(Date.parse(r.startedAt)) === date);
      return { date, count: items.length, totalSeconds: total(items), bySource: bySource(items) };
    });
    return ok({ from: d.from, to: d.to, timezone: 'Asia/Ho_Chi_Minh', totalCount: list.length, totalSeconds: total(list), bySource: bySource(list), byDay });
  }

  function weather() {
    const hour = Math.floor(now() / 3600_000) * 3600_000;
    const at = (t) => ({ time: iso(t), temperature: round(24 + 4 * wave(t, 8)), weatherCode: 3, description: 'Nhiều mây' });
    return ok({
      location: 'Hà Nội', latitude: 21.0285, longitude: 105.8542, fetchedAt: iso(now()), stale: false,
      current: { ...at(now()), humidity: 76, precipitation: 0 },
      hourly: Array.from({ length: 24 }, (_, i) => ({ ...at(hour + i * 3600_000), precipitationProbability: 20, precipitation: 0 })),
      daily: [0, 1, 2].map((i) => ({ date: localDate(now() + i * DAY), temperatureMax: 28, temperatureMin: 21, precipitationProbabilityMax: 30, precipitationSum: 0.5, weatherCode: 3, description: 'Nhiều mây' })),
      attribution: 'Weather data by Open-Meteo.com (https://open-meteo.com)',
    });
  }

  const DEVICES = [
    { deviceId: 'ESP32-A4F00F658C48', displayName: 'Chậu ban công', offset: 0, online: true },
    { deviceId: 'ESP32-B8D61A3F2C10', displayName: 'Luống sau nhà', offset: 6, online: true },
    { deviceId: 'ESP32-24A1604E9B7C', displayName: 'Nhà kính nhỏ', offset: -8, online: false },
  ];
  // Mỗi thiết bị giả có bơm riêng. Mã chứa "het-nuoc" thì bình nước trống để thử lỗi.
  const pumps = new Map();
  const commands = new Map();
  let commandNo = 0;
  const known = (id) => DEVICES.find((x) => x.deviceId === id)
    ?? { deviceId: id, offset: [...id].reduce((a, c) => a + c.charCodeAt(0), 0) % 12 - 4, online: true };
  function devicePump(id) {
    if (!pumps.has(id)) pumps.set(id, { on: false, mode: 'automatic', stopReason: 'BOOT', startedAt: 0, duration: 0, stoppedAt: -Infinity });
    const p = pumps.get(id);
    if (p.on && now() - p.startedAt >= p.duration * 1000) Object.assign(p, { on: false, stopReason: 'DURATION_REACHED', stoppedAt: p.startedAt + p.duration * 1000 });
    return p;
  }
  const hasWater = (id) => !id.toLowerCase().includes('het-nuoc');
  const pumpBody = (d) => {
    const p = devicePump(d.deviceId);
    return { deviceId: d.deviceId, online: d.online, pump: p.on, water: hasWater(d.deviceId), mode: p.mode, stopReason: p.stopReason,
      remainingSeconds: p.on ? Math.max(0, Math.round(p.duration - (now() - p.startedAt) / 1000)) : 0, receivedAt: iso(now()) };
  };

  function runCommand(d, action, seconds) {
    const p = devicePump(d.deviceId);
    let code = 'OK';
    if (action === 'pump_on') {
      if (p.on) code = 'PUMP_ALREADY_RUNNING';
      else if (!hasWater(d.deviceId)) code = 'WATER_EMPTY';
      else if (now() - p.stoppedAt < COOLDOWN * 1000) code = 'COOLING_DOWN';
      else Object.assign(p, { on: true, mode: 'manual_on', stopReason: 'NONE', startedAt: now(), duration: seconds ?? MAX_RUN });
    } else if (action === 'pump_off') {
      if (p.on) Object.assign(p, { on: false, stoppedAt: now() });
      Object.assign(p, { mode: 'manual_off', stopReason: 'MANUAL_OFF' });
    } else p.mode = 'automatic';
    const commandId = `cmd-${++commandNo}`;
    commands.set(commandId, { at: now(), code });
    return { status: 202, body: { commandId, deviceId: d.deviceId, action, status: 'PENDING' } };
  }

  function deviceRoute(method, url, body) {
    if (method === 'GET' && url.pathname === '/api/devices') {
      return ok(DEVICES.map((d) => ({ deviceId: d.deviceId, displayName: d.displayName, online: d.online, lastSeenAt: iso(now() - (d.online ? 5000 : 3 * 3600_000)) })));
    }
    const m = url.pathname.match(/^\/api\/devices\/([A-Za-z0-9_-]{1,32})\/(sensor-readings\/latest|pump\/status|pump\/(?:on|off|auto)|commands\/([A-Za-z0-9._-]+))$/);
    if (!m) return null;
    const d = known(m[1]);
    const what = m[2];
    if (method === 'GET' && what === 'sensor-readings/latest') {
      const t = now() + d.offset * 3600_000;
      const s = sample(t);
      return ok({ deviceId: d.deviceId, recordedAt: iso(now() - (d.online ? 5000 : 3 * 3600_000)), ...s,
        soil: round(s.soil - d.offset * 1.5), pumpStatus: devicePump(d.deviceId).on ? 1 : 0, waterStatus: hasWater(d.deviceId) ? 1 : 0 });
    }
    if (method === 'GET' && what === 'pump/status') return ok(pumpBody(d));
    if (method === 'GET' && m[3]) {
      const c = commands.get(m[3]);
      if (!c) return problem(404, 'COMMAND_NOT_FOUND', 'Không tìm thấy lệnh.');
      if (now() - c.at < 1500) return ok({ commandId: m[3], status: 'PENDING' });
      return ok({ commandId: m[3], status: c.code === 'OK' ? 'ACCEPTED' : 'REJECTED', code: c.code });
    }
    if (method !== 'POST') return null;
    if (!d.online) return problem(409, 'DEVICE_OFFLINE', 'Thiết bị đang mất kết nối nên chưa gửi được lệnh.');
    if (what === 'pump/on') {
      const seconds = body?.durationSeconds ?? null;
      if (seconds !== null && !(Number.isInteger(seconds) && seconds >= 1 && seconds <= MAX_RUN)) return problem(400, 'INVALID_DURATION', `durationSeconds phải từ 1 đến ${MAX_RUN} giây.`);
      return runCommand(d, 'pump_on', seconds);
    }
    return runCommand(d, what === 'pump/off' ? 'pump_off' : 'pump_auto');
  }

  function handle(method, url, body) {
    advance();
    const device = deviceRoute(method, url, body);
    if (device) return device;
    const parts = url.pathname.split('/').slice(2);
    const id = Number(parts.find((p) => /^\d+$/.test(p)));
    const route = `${method} ${url.pathname.replace(/\/\d+(?=\/|$)/, '/{id}')}`;
    const found = schedules.find((s) => s.id === id);
    const missing = () => problem(404, 'SCHEDULE_NOT_FOUND', `Không tìm thấy lịch tưới #${id}`);

    switch (route) {
      case 'GET /api/sensor-readings/latest':
        return ok({ recordedAt: iso(now() - 5000), ...sample(now()), pumpStatus: pump.on ? 1 : 0, waterStatus: pump.water ? 1 : 0 });
      case 'GET /api/pump/status': return ok(status());
      case 'POST /api/pump/on': {
        const requested = body?.durationSeconds ?? null;
        if (requested !== null && !(requested >= 1 && requested <= MAX_RUN)) return problem(400, 'INVALID_DURATION', `durationSeconds phải từ 1 đến ${MAX_RUN} giây.`);
        if (pump.run) return problem(409, 'RUN_IN_PROGRESS', 'Đang có một lượt tưới khác, hãy tắt hoặc đợi lượt đó kết thúc.');
        if (!pump.water) return problem(409, 'WATER_EMPTY', 'Đã hết nước, cần bổ sung nước vào bể.');
        if (now() - pump.stoppedAt < COOLDOWN * 1000) return problem(409, 'COOLING_DOWN', `Bơm đang nghỉ giữa hai lần chạy, thử lại sau khoảng ${COOLDOWN} giây.`);
        const logId = runs.length + 1;
        pump.run = { id: logId, startedAt: now(), requested, restore: pump.mode };
        runs.push({ logId, source: 'MANUAL', status: 'RUNNING', startedAt: iso(now()), endedAt: null, durationSeconds: 0, stopReason: null, scheduleId: null, estimated: false, message: null });
        pump.on = true;
        pump.mode = 'manual_on';
        return ok(status());
      }
      case 'POST /api/pump/off':
        if (pump.run) finish('MANUAL_STOP', now());
        else if (pump.mode !== 'automatic') pump.mode = 'manual_off';
        return ok(status());
      case 'POST /api/pump/auto':
        if (pump.run) return problem(409, 'RUN_IN_PROGRESS', 'Đang có lượt tưới, hãy tắt bơm trước khi chuyển sang chế độ tự động.');
        pump.mode = 'automatic';
        return ok(status());
      case 'GET /api/schedules': return ok(sorted());
      case 'POST /api/schedules': {
        const created = [...new Set(body.daysOfWeek)].map((dayOfWeek) => ({ dayOfWeek, startTime: `${body.startTime.slice(0, 5)}:00`, durationSeconds: body.durationSeconds, enabled: body.enabled ?? true, skippedDates: [] }));
        const error = created.map((s) => invalid(s)).find(Boolean);
        if (error) return error;
        for (const s of created) schedules.push(Object.assign(s, { id: nextId++ }));
        return { status: 201, body: created };
      }
      case 'PUT /api/schedules/{id}': {
        if (!found) return missing();
        const changed = { ...found, ...body, startTime: `${body.startTime.slice(0, 5)}:00` };
        const error = invalid(changed, id);
        if (error) return error;
        Object.assign(found, changed);
        return ok(found);
      }
      case 'PATCH /api/schedules/{id}/enabled':
        if (!found) return missing();
        found.enabled = body.enabled;
        return ok(found);
      case 'PATCH /api/schedules/enabled': {
        const changed = schedules.filter((s) => s.enabled !== body.enabled);
        for (const s of changed) s.enabled = body.enabled;
        return ok({ updated: changed.length });
      }
      case 'DELETE /api/schedules/{id}':
        if (!found) return missing();
        schedules = schedules.filter((s) => s !== found);
        return empty;
      case 'DELETE /api/schedules': schedules = []; return empty;
      case 'GET /api/schedules/next': { const n = next(); return n ? ok(nextBody(n)) : empty; }
      case 'POST /api/schedules/next/skip': {
        const n = next();
        if (!n) return problem(404, 'NO_UPCOMING_SCHEDULE', 'Không có lịch tưới nào sắp tới.');
        n.s.skippedDates.push(n.date);
        return ok(nextBody(n));
      }
      case 'DELETE /api/schedules/{id}/skip':
        if (!found) return missing();
        found.skippedDates = found.skippedDates.filter((d) => d !== url.searchParams.get('date'));
        return empty;
      case 'GET /api/statistics/sensors': return sensorStats(url);
      case 'GET /api/statistics/watering': return wateringStats(url);
      case 'GET /api/statistics/watering/runs': { const d = dates(url); return d.error ?? ok(inRange(url, d)); }
      case 'GET /api/weather/forecast': return weather();
      case 'GET /api/notifications':
        return ok(notifications.filter((n) => url.searchParams.get('unreadOnly') !== 'true' || !n.read));
      case 'POST /api/notifications/{id}/read': {
        const n = notifications.find((x) => x.id === id);
        if (!n) return problem(404, 'NOTIFICATION_NOT_FOUND', 'Không tìm thấy thông báo');
        n.read = true;
        return ok(n);
      }
      case 'POST /api/notifications/read-all': {
        const unread = notifications.filter((n) => !n.read);
        for (const n of unread) n.read = true;
        return ok({ updated: unread.length });
      }
      default: return { status: 404, body: { detail: 'Không có API này.' } };
    }
  }

  return { handle, pump };
}
