import { token, clearSession } from './accounts.js';

let expired = () => {};
export const onExpired = (fn) => { expired = fn; };
export const expireSession = () => { clearSession(); expired(); };

async function request(method, path, body, { auth = true } = {}) {
  try {
    const bearer = auth ? token() : null;
    const response = await fetch(path, {
      method,
      cache: 'no-store',
      signal: AbortSignal.timeout(35_000),
      headers: {
        'X-Requested-With': 'smart-garden',
        ...(bearer && { Authorization: `Bearer ${bearer}` }),
        ...(body && { 'Content-Type': 'application/json' }),
      },
      body: body && JSON.stringify(body),
    });
    const data = await response.json().catch(() => null);
    // Token hết hạn hoặc bị đổi (backend khởi động lại mà không đặt SMART_GARDEN_JWT_SECRET).
    if (response.status === 401 && bearer) expireSession();
    return { ok: response.ok, status: response.status, body: data };
  } catch {
    return { ok: false, status: 0, body: null };
  }
}

const get = (path) => request('GET', path);
const range = (from, to) => new URLSearchParams({ from, to });
const enc = encodeURIComponent;

// Tài khoản
export const register = (email, password) => request('POST', '/api/auth/register', { email, password }, { auth: false });
export const login = (email, password) => request('POST', '/api/auth/login', { email, password }, { auth: false });
export const realtimeTicket = () => request('POST', '/api/realtime/ticket');

// Thiết bị ESP32 của tài khoản
export const getDevices = () => get('/api/devices');
export const addDevice = (deviceId, displayName) => request('POST', '/api/devices', { deviceId, displayName });
export const getDeviceProvisioning = () => get('/api/devices/provision');
export const provisionDevice = (displayName) => request('POST', '/api/devices/provision', { displayName });
export const rotateDevicePassword = (deviceId) => request('POST', `/api/devices/${enc(deviceId)}/mqtt-password`);

// Khu vườn: mỗi khu gắn tối đa một ESP32. GET /api/gardens trả luôn số đo, trạng thái bơm và lượt tưới tiếp theo.
export const getGardens = () => get('/api/gardens');
export const createGarden = (name) => request('POST', '/api/gardens', { name });
export const assignDevice = (gardenId, deviceId) => request('PUT', `/api/gardens/${enc(gardenId)}/device`, { deviceId });

// Bơm theo khu: lệnh trả 202, kết quả đến sau khi ESP32 phản hồi qua MQTT.
const garden = (id, rest) => `/api/gardens/${enc(id)}${rest}`;
export const pumpOn = (id, durationSeconds) => request('POST', garden(id, '/pump/on'), durationSeconds ? { durationSeconds } : undefined);
export const pumpOff = (id) => request('POST', garden(id, '/pump/off'));
export const pumpAuto = (id) => request('POST', garden(id, '/pump/auto'));
export const getCommand = (id, commandId) => get(garden(id, `/commands/${enc(commandId)}`));

// Lịch tưới theo khu (khu phải có ESP32)
export const getSchedules = (id) => get(garden(id, '/schedules'));
export const getNextSchedule = (id) => get(garden(id, '/schedules/next'));
export const createSchedule = (id, data) => request('POST', garden(id, '/schedules'), data);
export const updateSchedule = (id, scheduleId, data) => request('PUT', garden(id, `/schedules/${scheduleId}`), data);
export const enableSchedule = (id, scheduleId, enabled) => request('PATCH', garden(id, `/schedules/${scheduleId}/enabled`), { enabled });
export const enableAll = (id, enabled) => request('PATCH', garden(id, '/schedules/enabled'), { enabled });
export const deleteSchedule = (id, scheduleId) => request('DELETE', garden(id, `/schedules/${scheduleId}`));
export const deleteAllSchedules = (id) => request('DELETE', garden(id, '/schedules'));
export const skipNext = (id) => request('POST', garden(id, '/schedules/next/skip'));
export const undoSkip = (id, scheduleId, date) => request('DELETE', garden(id, `/schedules/${scheduleId}/skip?date=${enc(date)}`));

// Thống kê và thông báo theo ESP32
const device = (id, rest) => `/api/devices/${enc(id)}${rest}`;
export const getSensorStats = (id, from, to) => get(device(id, `/statistics/sensors?${range(from, to)}`));
export const getWateringStats = (id, from, to) => get(device(id, `/statistics/watering?${range(from, to)}`));
export const getWateringRuns = (id, from, to, includeAttempts) =>
  get(device(id, `/statistics/watering/runs?${range(from, to)}&includeAttempts=${includeAttempts}`));
export const getNotifications = (id, unreadOnly) => get(device(id, `/notifications?unreadOnly=${unreadOnly}`));
export const readNotification = (id, notificationId) => request('POST', device(id, `/notifications/${notificationId}/read`));
export const readAllNotifications = (id) => request('POST', device(id, '/notifications/read-all'));

export const getWeather = () => get('/api/weather/forecast?hours=24');
