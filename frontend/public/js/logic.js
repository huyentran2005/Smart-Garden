export const LIMITS = { soilOn: 30, soilOff: 45, maxRunSeconds: 900, cooldownSeconds: 60 };

// ESP32 gửi mỗi 20 giây; backend lưu ngay khi nhận MQTT message.
export const STALE_AFTER_MS = 2 * 60_000;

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

export function soilState(value) {
  if (!isNumber(value)) return { key: 'unknown', text: 'Chưa có số đo' };
  if (value < LIMITS.soilOn) return { key: 'dry', text: 'Đất khô, cần tưới' };
  if (value < LIMITS.soilOff) return { key: 'ok', text: 'Đất hơi ẩm' };
  return { key: 'wet', text: 'Đất đủ ẩm' };
}

// Công tắc phao chỉ báo còn hoặc hết nước.
export function tankState(pump) {
  if (!pump) return { key: 'unknown', text: 'Không rõ', note: 'Chưa đọc được dữ liệu từ ESP32.' };
  if (pump.waterAvailable === false) return { key: 'empty', text: 'Hết nước', note: 'Châm thêm nước để bơm hoạt động lại.' };
  return { key: 'available', text: 'Còn nước', note: 'Bơm sẵn sàng lấy nước từ bình.' };
}

export function relativeTime(time, now) {
  const seconds = Math.max(0, Math.round((now - time) / 1000));
  if (seconds < 60) return `${seconds} giây trước`;
  if (seconds < 3600) return `${Math.floor(seconds / 60)} phút trước`;
  if (seconds < 86400) return `${Math.floor(seconds / 3600)} giờ trước`;
  return `${Math.floor(seconds / 86400)} ngày trước`;
}

const PUMP_MESSAGES = {
  'pump turned on': 'Đã bật bơm.',
  'pump turned off': 'Đã tắt bơm. Chế độ tự động đang tạm dừng.',
  'automatic mode enabled': 'Đã chuyển sang tưới tự động.',
  'water tank is empty': 'Không bật được bơm: bình đã hết nước.',
  'pump is cooling down': `Bơm vừa chạy xong. Hãy đợi tối đa ${LIMITS.cooldownSeconds} giây rồi bật lại.`,
  'pump could not be started': 'Bơm không khởi động được. Kiểm tra relay và mực nước.',
};

export function pumpError(status, body) {
  if (status === 401) return 'ESP32 từ chối lệnh: PUMP_API_KEY trong .env không khớp.';
  if (status === 403) return 'Máy chủ web từ chối lệnh. Hãy tải lại trang.';
  if (status === 503) return 'Chưa cấu hình ESP32_URL trong tệp .env.';
  if (status === 502 || status === 0) return 'Không kết nối được ESP32. Kiểm tra nguồn, Wi-Fi và địa chỉ IP.';
  return PUMP_MESSAGES[body?.message] ?? `Lệnh không thực hiện được (mã ${status}).`;
}

export const pumpSuccess = (body) => PUMP_MESSAGES[body?.message] ?? 'Đã thực hiện lệnh.';

// Khi trạng thái bơm tự đổi, dòng thông báo của lệnh trước không còn đúng.
// null: giữ nguyên; chuỗi: thay bằng nội dung này.
export function pumpChangeMessage(before, after) {
  if (!before || (before.pump === after.pump && before.mode === after.mode)) return null;
  if (!before.pump || after.pump) return '';
  if (!after.waterAvailable) return 'Bơm đã dừng vì bình hết nước.';
  return after.mode === 'manual_off'
    ? 'Bơm đã tự tắt. Tưới tự động đang tạm dừng.'
    : 'Bơm đã tự tắt.';
}

export function buildAlerts({ latest, pump, backendError, now }) {
  const alerts = [];
  if (backendError) {
    alerts.push({ level: 'critical', text: 'Không lấy được dữ liệu từ backend. Kiểm tra Spring Boot (cổng 8081) và cơ sở dữ liệu.' });
  } else if (latest && now - latest.time > STALE_AFTER_MS) {
    alerts.push({ level: 'warning', text: `Số đo đã cũ (${relativeTime(latest.time, now)}). Kiểm tra ESP32, Wi-Fi và HiveMQ.` });
  }
  if (pump && pump.waterAvailable === false) {
    alerts.push({ level: 'critical', text: 'Bình hết nước. Bơm bị khóa cho đến khi bạn châm thêm nước.' });
  }
  if (pump && pump.mode === 'manual_off' && latest && latest.soil !== null && latest.soil < LIMITS.soilOn) {
    alerts.push({ level: 'warning', text: 'Đất đang khô nhưng tưới tự động đã tạm dừng. Chọn “Bật tưới tự động” để hệ thống tự tưới.' });
  }
  return alerts;
}
