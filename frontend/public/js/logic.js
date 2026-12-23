// Quy tắc xử lý dữ liệu, không đụng tới DOM nên kiểm thử được.

// Phải khớp với include/config.h và phần pump trong application.yaml.
export const LIMITS = { soilOn: 30, soilOff: 45, maxRunSeconds: 900, cooldownSeconds: 60 };
// Múi giờ của vườn (APP_TIMEZONE trong backend).
export const TIME_ZONE = 'Asia/Ho_Chi_Minh';
// ESP32 gửi mỗi 20 giây, backend đồng bộ mỗi 30 giây.
export const STALE_AFTER_MS = 2 * 60_000;

export const DAY_NAMES = ['Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy', 'Chủ nhật'];
export const describeNext = (n) => `${DAY_NAMES[n.dayOfWeek - 1]}, ${formatTime(n.startsAt)}, tưới ${formatDuration(n.durationSeconds)}`;
export const SOURCE_NAMES = { SCHEDULE: 'Theo lịch', MANUAL: 'Thủ công', AUTO: 'Tự động' };
export const STATUS_NAMES = { RUNNING: 'Đang tưới', FINISHED: 'Hoàn thành', SKIPPED: 'Bỏ qua', FAILED: 'Lỗi' };
export const STOP_NAMES = {
  DURATION_REACHED: 'Đủ thời lượng', MANUAL_STOP: 'Bấm tắt', WATER_EMPTY: 'Hết nước',
  MAX_RUN_TIME: 'Chạm giới hạn thời gian', SOIL_TARGET_REACHED: 'Đất đã đủ ẩm', DEVICE_RESTARTED: 'ESP32 khởi động lại',
  SOIL_NO_RESPONSE: 'Độ ẩm đất không tăng đủ sau khi tưới',
  SOIL_SENSOR_FAULT: 'Lỗi cảm biến độ ẩm đất',
  DEVICE_ERROR: 'Không khởi động được bơm',
  DEVICE_STOPPED: 'ESP32 tự dừng', DEVICE_UNREACHABLE: 'Mất kết nối ESP32',
};

const isNumber = (v) => typeof v === 'number' && Number.isFinite(v);

export function normalizeReading(raw) {
  const time = Date.parse(raw?.recordedAt);
  if (!Number.isFinite(time)) return null;
  const pick = (v) => (isNumber(v) ? v : null);
  return {
    time,
    temperature: pick(raw.temperature),
    airHumidity: pick(raw.airHumidity),
    soil: pick(raw.soil),
    light: pick(raw.light),
    pumpStatus: pick(raw.pumpStatus),
    waterStatus: pick(raw.waterStatus),
  };
}

export const format = (v, digits = 1) => (isNumber(v)
  ? v.toLocaleString('vi-VN', { maximumFractionDigits: digits })
  : '–');

export function formatDuration(seconds) {
  const total = Math.max(0, Math.round(seconds));
  const m = Math.floor(total / 60);
  const s = total % 60;
  if (!m) return `${s} giây`;
  return s ? `${m} phút ${s} giây` : `${m} phút`;
}

const dateTime = new Intl.DateTimeFormat('vi-VN', {
  timeZone: TIME_ZONE, day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit',
});
export const formatTime = (value) => dateTime.format(new Date(value));

// yyyy-MM-dd theo giờ của vườn, cách hôm nay `back` ngày.
export function gardenDate(now = Date.now(), back = 0) {
  return new Intl.DateTimeFormat('en-CA', { timeZone: TIME_ZONE }).format(new Date(now - back * 86_400_000));
}

export function soilState(value) {
  if (!isNumber(value)) return { key: 'unknown', text: 'Chưa có số đo' };
  if (value < LIMITS.soilOn) return { key: 'dry', text: 'Đất khô, cần tưới' };
  if (value < LIMITS.soilOff) return { key: 'ok', text: 'Đất hơi ẩm' };
  return { key: 'wet', text: 'Đất đủ ẩm' };
}

// Backend trả mã lỗi trong trường code, phần lớn thông điệp là tiếng Anh nên dịch theo mã.
export const ERROR_TEXT = {
  AUTHENTICATION_REQUIRED: 'Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.',
  EMAIL_ALREADY_REGISTERED: 'Email này đã được đăng ký.',
  INVALID_CREDENTIALS: 'Sai email hoặc mật khẩu.',
  INVALID_PASSWORD: 'Mật khẩu tối đa 72 byte (khoảng 72 ký tự không dấu).',
  USER_NOT_FOUND: 'Tài khoản không còn tồn tại. Hãy đăng ký lại.',
  DEVICE_ALREADY_REGISTERED: 'Mã ESP32 này đã được đăng ký (có thể bởi tài khoản khác).',
  DEVICE_NOT_FOUND: 'Không tìm thấy ESP32 này trong tài khoản.',
  DEVICE_REQUIRED: 'Hãy chọn một khu đã gán ESP32.',
  INVALID_DEVICE_ID: 'Mã thiết bị dài 1–32 ký tự, chỉ gồm chữ không dấu, số, dấu gạch ngang hoặc gạch dưới.',
  GARDEN_NOT_FOUND: 'Không tìm thấy khu vườn này.',
  INVALID_GARDEN_ID: 'Mã khu vườn không hợp lệ.',
  GARDEN_ALREADY_HAS_DEVICE: 'Khu này đã có ESP32. Backend chưa cho đổi thiết bị của khu.',
  GARDEN_DEVICE_REQUIRED: 'Khu này chưa có ESP32. Hãy gán thiết bị trước.',
  GARDEN_DEVICE_CHANGED: 'ESP32 của khu vừa thay đổi, hãy thử lại.',
  DEVICE_WATERING_IN_PROGRESS: 'ESP32 đang tưới hoặc còn lệnh chờ. Đợi bơm dừng rồi gán lại.',
  DEVICE_OFFLINE: 'ESP32 đang mất kết nối nên chưa gửi được lệnh.',
  COMMAND_IN_PROGRESS: 'Đang có một lệnh khác chờ ESP32 phản hồi, hãy đợi ít giây.',
  COMMAND_NOT_FOUND: 'Không tìm thấy lệnh này.',
  PUMP_ALREADY_RUNNING: 'Bơm đang chạy. Hãy tắt bơm rồi bật lại nếu muốn đổi thời gian.',
  INVALID_DURATION: `Thời gian tưới phải từ 1 đến ${LIMITS.maxRunSeconds} giây.`,
};

export function errorText(response) {
  if (response.status === 0) return 'Không kết nối được máy chủ web.';
  const code = response.body?.code;
  if (code && ERROR_TEXT[code]) return ERROR_TEXT[code];
  if (response.status === 401) return ERROR_TEXT.AUTHENTICATION_REQUIRED;
  if (code && response.body.detail) return response.body.detail;
  if (response.status === 400) return 'Thông tin chưa hợp lệ. Kiểm tra lại các ô nhập.';
  if (response.status === 502) return 'Không kết nối được backend.';
  return response.body?.detail ?? `Không thực hiện được (mã ${response.status}).`;
}

export function relativeTime(time, now) {
  const seconds = Math.max(0, Math.round((now - time) / 1000));
  if (seconds < 60) return `${seconds} giây trước`;
  if (seconds < 3600) return `${Math.floor(seconds / 60)} phút trước`;
  if (seconds < 86400) return `${Math.floor(seconds / 3600)} giờ trước`;
  return `${Math.floor(seconds / 86400)} ngày trước`;
}

// Chia chuỗi số liệu thành các đoạn liền nhau, chỗ thiếu khung thời gian để trống.
export function toSegments(series, key, granularity) {
  const gap = (granularity === 'DAY' ? 86_400_000 : 3_600_000) * 1.5;
  const segments = [];
  let previous = null;
  for (const point of series) {
    if (!isNumber(point[key])) { previous = null; continue; }
    const time = Date.parse(point.time);
    if (previous === null || time - previous > gap) segments.push([]);
    segments.at(-1).push({ time, value: point[key] });
    previous = time;
  }
  return segments;
}

export const NOTIFICATION_TITLES = { WATER_EMPTY: 'Hết nước', SOIL_MOISTURE_LOW: 'Đất khô', DEVICE_ERROR: 'Lỗi thiết bị' };

// Kèm thời điểm tạo vì id có thể lặp lại khi database được tạo mới.
export const notificationKey = (n) => `${n.deviceId ?? ''}:${n.id}:${n.createdAt}`;

export function unseenNotifications(unread, seen) {
  const known = new Set(seen);
  return unread.filter((n) => !n.read && !known.has(notificationKey(n))).reverse();
}

export function pushState(supported, permission, enabled) {
  if (!supported) return { on: false, button: '', text: 'Trình duyệt không hỗ trợ. Mở web bằng http://localhost hoặc https.' };
  if (permission === 'denied') {
    return { on: false, button: '', text: 'Trình duyệt đang chặn thông báo. Bấm biểu tượng cạnh thanh địa chỉ, cho phép Thông báo rồi tải lại trang.' };
  }
  if (permission === 'granted' && enabled) return { on: true, button: 'Tắt thông báo', text: 'Đang bật. Có thông báo mới, máy sẽ báo cho bạn.' };
  return { on: false, button: 'Bật thông báo', text: 'Đang tắt.' };
}

// ---- Khu vườn 3D ----
// soilMin/soilMax: khoảng độ ẩm đất cây ưa thích (gợi ý, không điều khiển bơm).
export const PLANTS = {
  'rau-muong': { name: 'Rau muống', soilMin: 50, soilMax: 80 },
  'xa-lach': { name: 'Xà lách', soilMin: 40, soilMax: 65 },
  'ca-chua': { name: 'Cà chua', soilMin: 35, soilMax: 60 },
  'ot': { name: 'Ớt', soilMin: 30, soilMax: 55 },
  'hoa-hong': { name: 'Hoa hồng', soilMin: 30, soilMax: 50 },
};
export const MAX_ZONES = 9;
// Giống firmware (docs/wifi-setup.md): 1–32 ký tự, phân biệt hoa thường.
export const DEVICE_ID = /^[A-Za-z0-9_-]{1,32}$/;

export function plantAdvice(plantKey, soil) {
  const plant = PLANTS[plantKey];
  if (!isNumber(soil)) return { key: 'unknown', text: 'Chưa có số đo' };
  if (!plant) return { key: 'good', text: 'Chưa chọn loại cây' };
  if (soil < plant.soilMin) return { key: 'dry', text: `Đất hơi khô cho ${plant.name.toLowerCase()} (cần ${plant.soilMin}–${plant.soilMax}%)` };
  if (soil > plant.soilMax) return { key: 'wet', text: `Đất hơi ướt cho ${plant.name.toLowerCase()} (cần ${plant.soilMin}–${plant.soilMax}%)` };
  return { key: 'good', text: `Độ ẩm phù hợp cho ${plant.name.toLowerCase()}` };
}

// Màu mặt đất: khô là nâu nhạt, ướt là nâu sẫm.
export function soilColor(soil) {
  if (!isNumber(soil)) return '#9a9a8c';
  const t = Math.min(1, Math.max(0, soil / 80));
  const mix = (a, b) => Math.round(a + (b - a) * t);
  return `rgb(${mix(204, 84)}, ${mix(164, 54)}, ${mix(118, 30)})`;
}

// Backend trả { deviceId, displayName, createdAt }.
export function normalizeDevices(body) {
  if (!Array.isArray(body)) return [];
  const seen = new Set();
  const out = [];
  for (const raw of body) {
    const id = raw?.deviceId;
    if (typeof id !== 'string' || !DEVICE_ID.test(id) || seen.has(id)) continue;
    seen.add(id);
    const name = raw.displayName;
    out.push({
      id,
      name: typeof name === 'string' && name.trim() ? name.trim().slice(0, 100) : id,
      createdAt: Date.parse(raw.createdAt) || null,
    });
  }
  return out;
}

// Backend chưa lưu loại cây nên loại cây của từng khu nhớ trong trình duyệt (plants: { [gardenId]: key }).
export function normalizeGardens(body, plants = {}) {
  if (!Array.isArray(body)) return [];
  const ids = new Set();
  const out = [];
  for (const raw of body) {
    const id = Number.isSafeInteger(raw?.id) ? String(raw.id) : null;
    if (!id || ids.has(id) || typeof raw.name !== 'string') continue;
    ids.add(id);
    const deviceId = typeof raw.deviceId === 'string' && DEVICE_ID.test(raw.deviceId) ? raw.deviceId : null;
    out.push({
      id,
      name: raw.name.slice(0, 100),
      plant: plants[id] in PLANTS ? plants[id] : null,
      deviceId,
      snapshot: deviceId ? {
        reading: raw.latestReading ? normalizeReading(raw.latestReading) : null,
        pump: raw.pump ? normalizePump(raw.pump) : null,
        next: raw.nextWatering ?? null,
      } : null,
    });
  }
  return out.slice(0, MAX_ZONES);
}

export function validateZone({ name, plant, deviceId }) {
  if (!name?.trim()) return 'Hãy nhập tên khu.';
  if (name.trim().length > 100) return 'Tên khu tối đa 100 ký tự.';
  if (!(plant in PLANTS)) return 'Hãy chọn loại cây.';
  if (deviceId && !DEVICE_ID.test(deviceId)) return 'Mã thiết bị không hợp lệ.';
  return '';
}

// ---- Tài khoản (backend: email + mật khẩu 8–72 ký tự, tối đa 72 byte) ----
export const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

export function validateAccount({ email, password, confirm }, mode) {
  if (!EMAIL.test(email ?? '') || email.length > 254) return 'Hãy nhập một địa chỉ email hợp lệ.';
  const pw = password ?? '';
  if (pw.length < 8) return 'Mật khẩu cần ít nhất 8 ký tự.';
  if (pw.length > 72 || new TextEncoder().encode(pw).length > 72) return 'Mật khẩu tối đa 72 byte (khoảng 72 ký tự không dấu).';
  if (mode === 'register' && pw !== confirm) return 'Hai mật khẩu chưa giống nhau.';
  return '';
}

// Phiên đăng nhập: { token, email, expiresAt }. Backend cấp token 1 giờ, chưa có API gia hạn.
export function sessionFromAuth(body, now = Date.now()) {
  if (typeof body?.accessToken !== 'string' || !body.accessToken || typeof body.email !== 'string') return null;
  const seconds = isNumber(body.expiresIn) ? body.expiresIn : 3600;
  return { token: body.accessToken, email: body.email, expiresAt: now + seconds * 1000 };
}
export const sessionValid = (session, now = Date.now()) => !!session?.token && isNumber(session.expiresAt) && session.expiresAt - 30_000 > now;

export function validateDevice({ id, name }, existing = []) {
  if (!DEVICE_ID.test(id ?? '')) return ERROR_TEXT.INVALID_DEVICE_ID;
  if (!name?.trim()) return 'Hãy đặt tên cho thiết bị.';
  if (name.trim().length > 100) return 'Tên gọi tối đa 100 ký tự.';
  if (existing.some((d) => d.id === id)) return 'Thiết bị này đã được thêm.';
  return '';
}

// ---- Bơm theo từng khu và tổng quan nhiều khu ----
export const PUMP_MODE_NAMES = {
  automatic: 'Tự động', automatic_locked: 'Đã khóa tưới tự động', manual_on: 'Đang bật tay', manual_off: 'Đã tắt tay',
};
export const DEVICE_STOP_NAMES = {
  BOOT: 'Vừa khởi động', NONE: 'Đang chạy', MANUAL_OFF: 'Đã tắt tay', WATER_EMPTY: 'Dừng vì hết nước',
  DURATION_REACHED: 'Đủ thời gian đã chọn', MAX_RUN_TIME: 'Dừng vì đạt 15 phút', SOIL_TARGET_REACHED: 'Dừng vì đất đã đủ ẩm',
  SOIL_NO_RESPONSE: STOP_NAMES.SOIL_NO_RESPONSE,
  SOIL_SENSOR_FAULT: STOP_NAMES.SOIL_SENSOR_FAULT,
  DEVICE_ERROR: STOP_NAMES.DEVICE_ERROR,
};
// Mã kết quả ESP32 gửi lại sau mỗi lệnh (docs/mqtt-control.md).
export const ACK_TEXT = {
  OK: 'Thiết bị đã nhận lệnh.',
  INVALID_COMMAND: 'Thiết bị không hiểu lệnh này.',
  INVALID_DURATION: 'Thời gian tưới không hợp lệ (từ 1 đến 900 giây).',
  CLOCK_NOT_READY: 'Thiết bị chưa đồng bộ giờ mạng, hãy thử lại sau ít giây.',
  EXPIRED: 'Lệnh đến thiết bị quá muộn nên bị bỏ, hãy thử lại.',
  WATER_EMPTY: 'Bình nước đã hết, hãy bổ sung nước.',
  COOLING_DOWN: `Bơm đang nghỉ giữa hai lần chạy, thử lại sau khoảng ${LIMITS.cooldownSeconds} giây.`,
  PUMP_ALREADY_RUNNING: 'Bơm đang chạy. Hãy tắt bơm rồi bật lại nếu muốn đổi thời gian.',
  DEVICE_ERROR: 'Thiết bị báo lỗi khi thực hiện lệnh.',
  STORAGE_ERROR: 'Thiết bị không ghi được bộ nhớ nên từ chối lệnh.',
  INTERRUPTED: 'Thiết bị khởi động lại giữa chừng. Hãy kiểm tra trạng thái rồi gửi lại.',
};
export const ackText = (code) => ACK_TEXT[code] ?? `Thiết bị từ chối lệnh (${code ?? 'không rõ mã'}).`;

// Trạng thái lệnh bơm (DeviceCommandResponse.state). PENDING và PUBLISHED là còn đang chờ.
export const COMMAND_PENDING = ['PENDING', 'PUBLISHED'];
export function commandOutcome(command) {
  const state = command?.state;
  if (!state || COMMAND_PENDING.includes(state)) return null;
  switch (state) {
    case 'ACCEPTED': return { ok: true, text: '' };
    case 'REJECTED': return { ok: false, text: ackText(command.code) };
    case 'EXPIRED': return { ok: false, text: 'Lệnh hết hạn trước khi ESP32 nhận được. Hãy thử lại.' };
    case 'SUPERSEDED': return { ok: false, text: 'Lệnh bị thay bằng một lệnh mới hơn.' };
    case 'INTERRUPTED_UNKNOWN': return { ok: false, text: 'Kết nối bị gián đoạn nên chưa biết ESP32 đã làm theo lệnh chưa. Hãy xem trạng thái bơm trước khi gửi lại.' };
    default: return { ok: false, text: 'Chưa xác nhận được ESP32 đã làm theo lệnh hay chưa. Hãy xem trạng thái bơm trước khi gửi lại.' };
  }
}

const bool = (v) => (typeof v === 'boolean' ? v : null);
// PumpStatusResponse: deviceReachable, pumpRunning, waterAvailable, mode, stopReason, remainingSeconds, activeRun.
export function normalizePump(raw, now = Date.now()) {
  if (!raw || typeof raw !== 'object') return null;
  return {
    online: bool(raw.deviceReachable),
    running: bool(raw.pumpRunning),
    water: bool(raw.waterAvailable),
    mode: typeof raw.mode === 'string' ? raw.mode : null,
    stopReason: typeof raw.stopReason === 'string' ? raw.stopReason : null,
    remaining: isNumber(raw.remainingSeconds) ? Math.max(0, raw.remainingSeconds) : (isNumber(raw.activeRun?.remainingSeconds) ? raw.activeRun.remainingSeconds : null),
    source: typeof raw.activeRun?.source === 'string' ? raw.activeRun.source : null,
    at: now,
    statusAt: Date.parse(raw.lastStatusReceivedAt) || now,
  };
}

// Tình trạng của một khu: gộp số đo, trạng thái bơm và độ tươi của dữ liệu.
export function zoneState(zone, entry, now = Date.now()) {
  const reading = entry?.reading ?? null;
  const pump = entry?.pump ?? null;
  const controlOnline = !!zone.deviceId && pump?.online === true && now - (pump.statusAt ?? pump.at) < 45_000;
  const online = !!zone.deviceId && !!reading && now - reading.time < STALE_AFTER_MS
    && pump?.online !== false && (pump?.online !== true || controlOnline);
  const advice = plantAdvice(zone.plant, reading?.soil);
  const running = (controlOnline || online) && (pump?.running ?? (reading?.pumpStatus === 1 ? true : null)) === true;
  const water = !(controlOnline || online) ? null : (pump?.water ?? (reading?.waterStatus === 1 ? true : reading?.waterStatus === 0 ? false : null));
  const key = !zone.deviceId ? 'nodevice' : !reading ? 'unknown' : !online ? 'offline' : advice.key;
  return { reading, pump, online, controlOnline, hasDevice: !!zone.deviceId, advice, running, water, key };
}

export function pumpRemaining(state, now = Date.now()) {
  if (!state.running || state.pump?.remaining == null) return null;
  return Math.max(0, state.pump.remaining - (now - state.pump.at) / 1000);
}

export function zonePumpControls(state, busy = false) {
  const ready = state.controlOnline && !busy;
  return { on: !!ready && !state.running && state.water === true, off: state.hasDevice, auto: !!ready && state.pump?.mode !== 'automatic' };
}

export function summarizeGarden(zones, entries, now = Date.now()) {
  const sum = { total: zones.length, dry: 0, wet: 0, good: 0, offline: 0, noData: 0, noDevice: 0, noWater: 0, pumping: 0 };
  for (const zone of zones) {
    const s = zoneState(zone, entries.get(zone.deviceId), now);
    if (s.key === 'dry') sum.dry++;
    else if (s.key === 'wet') sum.wet++;
    else if (s.key === 'good') sum.good++;
    else if (s.key === 'offline') sum.offline++;
    else if (s.key === 'nodevice') sum.noDevice++;
    else sum.noData++;
    if (s.water === false) sum.noWater++;
    if (s.running) sum.pumping++;
  }
  return sum;
}

export function buildZoneAlerts(zones, entries, now = Date.now()) {
  const list = [];
  for (const zone of zones) {
    const s = zoneState(zone, entries.get(zone.deviceId), now);
    if (s.key === 'nodevice') list.push({ level: 'warning', zone: zone.id, text: `${zone.name}: chưa gán ESP32, khu này chưa có số đo.` });
    else if (s.key === 'offline') list.push({ level: 'critical', zone: zone.id, text: `${zone.name}: thiết bị mất kết nối, số đo cuối ${relativeTime(s.reading.time, now)}.` });
    else if (s.water === false) list.push({ level: 'critical', zone: zone.id, text: `${zone.name}: bình hết nước, cần bổ sung.` });
    if (s.key === 'dry') list.push({ level: 'warning', zone: zone.id, text: `${zone.name}: ${s.advice.text}.` });
  }
  return list.sort((a, b) => (a.level === b.level ? 0 : a.level === 'critical' ? -1 : 1));
}
