// Quy tắc xử lý dữ liệu, không đụng tới DOM nên kiểm thử được.

// Phải khớp với include/config.h và phần pump trong application.yaml.
export const LIMITS = { soilOn: 30, soilOff: 45, maxRunSeconds: 900, cooldownSeconds: 60 };
// Múi giờ của vườn (APP_TIMEZONE trong backend).
export const TIME_ZONE = 'Asia/Ho_Chi_Minh';
// ESP32 gửi mỗi 20 giây, backend đồng bộ mỗi 30 giây.
export const STALE_AFTER_MS = 2 * 60_000;

export const DAY_NAMES = ['Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy', 'Chủ nhật'];
export const SOURCE_NAMES = { SCHEDULE: 'Theo lịch', MANUAL: 'Thủ công', AUTO: 'Tự động' };
export const STATUS_NAMES = { RUNNING: 'Đang tưới', FINISHED: 'Hoàn thành', SKIPPED: 'Bỏ qua', FAILED: 'Lỗi' };
export const STOP_NAMES = {
  DURATION_REACHED: 'Đủ thời lượng', MANUAL_STOP: 'Bấm tắt', WATER_EMPTY: 'Hết nước',
  MAX_RUN_TIME: 'Chạm giới hạn thời gian', DEVICE_STOPPED: 'ESP32 tự dừng', DEVICE_UNREACHABLE: 'Mất kết nối ESP32',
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

// Ưu tiên trạng thái từ API bơm, nếu không có thì dùng số đo mới nhất.
export function tankState(pump, latest) {
  const live = pump?.waterAvailable;
  const saved = latest?.waterStatus === 1 ? true : latest?.waterStatus === 0 ? false : null;
  const water = typeof live === 'boolean' ? live : saved;
  if (water === null) return { key: 'unknown', text: 'Không rõ', note: 'Chưa có dữ liệu mực nước.' };
  const old = !pump?.deviceReachable ? ' Đây là số đo đã lưu gần nhất.' : '';
  return water
    ? { key: 'available', text: 'Còn nước', note: `Bơm có thể lấy nước từ bình.${old}` }
    : { key: 'empty', text: 'Hết nước', note: `Châm thêm nước để bơm hoạt động lại.${old}` };
}

// Nút nào được bấm, dựa theo cách backend kiểm tra lệnh.
export function pumpControls(pump, busy = false) {
  const reachable = pump?.deviceReachable === true;
  const running = pump?.pumpRunning === true;
  const active = Boolean(pump?.activeRun);
  return {
    on: !busy && reachable && !running && !active && pump.waterAvailable !== false,
    off: !busy,
    auto: !busy && reachable && !active && pump.mode !== 'automatic',
  };
}

export function pumpModeText(pump) {
  if (pump.activeRun) return pump.activeRun.source === 'SCHEDULE' ? 'Đang tưới theo lịch' : 'Đang tưới thủ công';
  return {
    automatic: 'Tưới tự động theo độ ẩm đất đang bật',
    manual_on: 'Bơm được bật thủ công',
    manual_off: 'Tưới tự động đang tạm dừng',
  }[pump.mode] ?? 'Không rõ chế độ';
}

// null: giữ thông báo; chuỗi: thay thông báo cũ khi bơm tự đổi trạng thái.
export function pumpChangeMessage(before, after) {
  if (!before || before.pumpRunning === after.pumpRunning) return null;
  if (!before.pumpRunning || after.pumpRunning !== false) return '';
  return after.waterAvailable === false ? 'Bơm đã dừng vì bình hết nước.' : 'Bơm đã dừng.';
}

// Thông báo lỗi của backend đã bằng tiếng Việt trong trường detail.
export function errorText(response) {
  if (response.status === 0) return 'Không kết nối được máy chủ web.';
  if (response.body?.code && response.body.detail) return response.body.detail;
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

export function buildAlerts({ latest, pump, backendError, now }) {
  const alerts = [];
  if (backendError) {
    alerts.push({ level: 'critical', text: 'Không lấy được dữ liệu từ backend. Kiểm tra Spring Boot (cổng 8081) và cơ sở dữ liệu.' });
  } else if (latest && now - latest.time > STALE_AFTER_MS) {
    alerts.push({ level: 'warning', text: `Số đo đã cũ (${relativeTime(latest.time, now)}). Kiểm tra ESP32, Wi-Fi và ThingSpeak.` });
  }
  if (tankState(pump, latest).key === 'empty') {
    alerts.push({ level: 'critical', text: 'Bình hết nước. Cần châm thêm nước.' });
  }
  if (pump?.mode === 'manual_off' && !pump.activeRun && latest && latest.soil !== null && latest.soil < LIMITS.soilOn) {
    alerts.push({ level: 'warning', text: 'Đất đang khô nhưng tưới tự động đã tạm dừng. Chọn “Bật tưới tự động” để hệ thống tự tưới.' });
  }
  return alerts;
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
export const notificationKey = (n) => `${n.id}:${n.createdAt}`;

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
  if (!plant || !isNumber(soil)) return { key: 'unknown', text: 'Chưa có số đo' };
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

export function normalizeDevices(body) {
  if (!Array.isArray(body)) return [];
  const seen = new Set();
  const out = [];
  for (const item of body) {
    const raw = typeof item === 'string' ? { deviceId: item } : item;
    const id = raw?.deviceId ?? raw?.id;
    if (typeof id !== 'string' || !DEVICE_ID.test(id) || seen.has(id)) continue;
    seen.add(id);
    const name = raw.displayName ?? raw.name;
    out.push({
      id,
      name: typeof name === 'string' && name.trim() ? name.trim().slice(0, 60) : id,
      online: typeof raw.online === 'boolean' ? raw.online : null,
      lastSeenAt: Date.parse(raw.lastSeenAt) || null,
    });
  }
  return out;
}

// Đọc danh sách khu từ bộ nhớ trình duyệt, bỏ phần tử sai để không hỏng trang.
export function sanitizeZones(raw) {
  if (!Array.isArray(raw)) return [];
  const ids = new Set();
  return raw.filter((z) => z && typeof z.id === 'string' && !ids.has(z.id) && ids.add(z.id)
    && typeof z.name === 'string' && z.plant in PLANTS && DEVICE_ID.test(z.deviceId ?? ''))
    .slice(0, MAX_ZONES)
    .map((z) => ({ id: z.id, name: z.name.slice(0, 40), plant: z.plant, deviceId: z.deviceId }));
}

export function validateZone({ name, plant, deviceId }) {
  if (!name?.trim()) return 'Hãy nhập tên khu.';
  if (!(plant in PLANTS)) return 'Hãy chọn loại cây.';
  if (!DEVICE_ID.test(deviceId ?? '')) return 'Hãy chọn thiết bị ESP32.';
  return '';
}

// ---- Tài khoản và thiết bị (bản giả lập, chờ backend) ----
export const USERNAME = /^[A-Za-z0-9_.-]{3,30}$/;

export function validateAccount({ username, password, confirm }, mode) {
  if (!USERNAME.test(username ?? '')) return 'Tên đăng nhập dài 3–30 ký tự, chỉ gồm chữ không dấu, số, dấu chấm, gạch ngang và gạch dưới.';
  if ((password ?? '').length < 6) return 'Mật khẩu cần ít nhất 6 ký tự.';
  if (mode === 'register' && password !== confirm) return 'Hai mật khẩu chưa giống nhau.';
  return '';
}

export function validateDevice({ id, name }, existing = [], ignoreId = null) {
  if (!DEVICE_ID.test(id ?? '')) return 'Mã thiết bị dài 1–32 ký tự, chỉ gồm chữ không dấu, số, dấu gạch ngang hoặc gạch dưới.';
  if (!name?.trim()) return 'Hãy đặt tên cho thiết bị.';
  if (existing.some((d) => d.id === id && d.id !== ignoreId)) return 'Thiết bị này đã được thêm.';
  return '';
}

export function sanitizeDevices(raw) {
  if (!Array.isArray(raw)) return [];
  const seen = new Set();
  return raw.filter((d) => d && typeof d.id === 'string' && DEVICE_ID.test(d.id) && typeof d.name === 'string'
    && !seen.has(d.id) && seen.add(d.id))
    .slice(0, 30).map((d) => ({ id: d.id, name: d.name.slice(0, 60) }));
}

// ---- Bơm theo từng thiết bị và tổng quan nhiều khu ----
export const PUMP_MODE_NAMES = { automatic: 'Tự động', manual_on: 'Đang bật tay', manual_off: 'Đã tắt tay' };
export const DEVICE_STOP_NAMES = {
  BOOT: 'Vừa khởi động', NONE: 'Đang chạy', MANUAL_OFF: 'Đã tắt tay', WATER_EMPTY: 'Dừng vì hết nước',
  DURATION_REACHED: 'Đủ thời gian đã chọn', MAX_RUN_TIME: 'Dừng vì đạt 15 phút', SOIL_TARGET_REACHED: 'Dừng vì đất đã đủ ẩm',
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

const bool = (v) => (typeof v === 'boolean' ? v : null);
export function normalizePump(raw, now = Date.now()) {
  if (!raw || typeof raw !== 'object') return null;
  return {
    online: bool(raw.online),
    running: bool(raw.pump),
    water: bool(raw.water),
    mode: typeof raw.mode === 'string' ? raw.mode : null,
    stopReason: typeof raw.stopReason === 'string' ? raw.stopReason : null,
    remaining: isNumber(raw.remainingSeconds) ? Math.max(0, raw.remainingSeconds) : null,
    at: now,
  };
}

// Tình trạng của một khu: gộp số đo, trạng thái bơm và độ tươi của dữ liệu.
export function zoneState(zone, entry, now = Date.now()) {
  const reading = entry?.reading ?? null;
  const pump = entry?.pump ?? null;
  const online = !!reading && now - reading.time < STALE_AFTER_MS && pump?.online !== false;
  const advice = plantAdvice(zone.plant, reading?.soil);
  const running = online && (pump?.running ?? (reading?.pumpStatus === 1 ? true : null)) === true;
  const water = !online ? null : (pump?.water ?? (reading?.waterStatus === 1 ? true : reading?.waterStatus === 0 ? false : null));
  return { reading, pump, online, advice, running, water, key: !reading ? 'unknown' : !online ? 'offline' : advice.key };
}

export function pumpRemaining(state, now = Date.now()) {
  if (!state.running || state.pump?.remaining == null) return null;
  return Math.max(0, state.pump.remaining - (now - state.pump.at) / 1000);
}

export function zonePumpControls(state, busy = false) {
  if (busy || !state.online) return { on: false, off: false, auto: false };
  return { on: !state.running && state.water !== false, off: true, auto: state.pump?.mode !== 'automatic' };
}

export function summarizeGarden(zones, entries, now = Date.now()) {
  const sum = { total: zones.length, dry: 0, wet: 0, good: 0, offline: 0, noData: 0, noWater: 0, pumping: 0 };
  for (const zone of zones) {
    const s = zoneState(zone, entries.get(zone.deviceId), now);
    if (s.key === 'dry') sum.dry++;
    else if (s.key === 'wet') sum.wet++;
    else if (s.key === 'good') sum.good++;
    else if (s.key === 'offline') sum.offline++;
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
    if (s.key === 'offline') list.push({ level: 'critical', zone: zone.id, text: `${zone.name}: thiết bị mất kết nối, số đo cuối ${relativeTime(s.reading.time, now)}.` });
    else if (s.water === false) list.push({ level: 'critical', zone: zone.id, text: `${zone.name}: bình hết nước, cần bổ sung.` });
    if (s.key === 'dry') list.push({ level: 'warning', zone: zone.id, text: `${zone.name}: ${s.advice.text}.` });
  }
  return list.sort((a, b) => (a.level === b.level ? 0 : a.level === 'critical' ? -1 : 1));
}
