async function request(method, path, body) {
  try {
    const response = await fetch(path, {
      method,
      cache: 'no-store',
      signal: AbortSignal.timeout(35_000),
      headers: {
        'X-Requested-With': 'smart-garden',
        ...(body && { 'Content-Type': 'application/json' }),
      },
      body: body && JSON.stringify(body),
    });
    const data = await response.json().catch(() => null);
    return { ok: response.ok, status: response.status, body: data };
  } catch {
    return { ok: false, status: 0, body: null };
  }
}

const get = (path) => request('GET', path);
const range = (from, to) => new URLSearchParams({ from, to });

export const getLatest = () => get('/api/sensor-readings/latest');

export const getPump = () => get('/api/pump/status');
export const pumpOn = (durationSeconds) => request('POST', '/api/pump/on', durationSeconds ? { durationSeconds } : undefined);
export const pumpOff = () => request('POST', '/api/pump/off');
export const pumpAuto = () => request('POST', '/api/pump/auto');

export const getSchedules = () => get('/api/schedules');
export const getNextSchedule = () => get('/api/schedules/next');
export const createSchedule = (data) => request('POST', '/api/schedules', data);
export const updateSchedule = (id, data) => request('PUT', `/api/schedules/${id}`, data);
export const enableSchedule = (id, enabled) => request('PATCH', `/api/schedules/${id}/enabled`, { enabled });
export const enableAll = (enabled) => request('PATCH', '/api/schedules/enabled', { enabled });
export const deleteSchedule = (id) => request('DELETE', `/api/schedules/${id}`);
export const deleteAllSchedules = () => request('DELETE', '/api/schedules');
export const skipNext = () => request('POST', '/api/schedules/next/skip');
export const undoSkip = (id, date) => request('DELETE', `/api/schedules/${id}/skip?date=${encodeURIComponent(date)}`);

export const getSensorStats = (from, to) => get(`/api/statistics/sensors?${range(from, to)}`);
export const getWateringStats = (from, to) => get(`/api/statistics/watering?${range(from, to)}`);
export const getWateringRuns = (from, to, includeAttempts) =>
  get(`/api/statistics/watering/runs?${range(from, to)}&includeAttempts=${includeAttempts}`);

export const getWeather = () => get('/api/weather/forecast?hours=24');

export const getNotifications = (unreadOnly) => get(`/api/notifications?unreadOnly=${unreadOnly}`);
export const readNotification = (id) => request('POST', `/api/notifications/${id}/read`);
export const readAllNotifications = () => request('POST', '/api/notifications/read-all');

export const getDevices = () => get('/api/devices');
export const getDeviceReading = (deviceId) => get(`/api/devices/${encodeURIComponent(deviceId)}/sensor-readings/latest`);

// Bơm theo thiết bị (docs/multi-device.md mục 10). Lệnh trả 202 rồi kết quả đến sau khi ESP32 phản hồi.
const device = (id, rest) => `/api/devices/${encodeURIComponent(id)}${rest}`;
export const getDevicePump = (id) => get(device(id, '/pump/status'));
export const pumpDeviceOn = (id, durationSeconds) => request('POST', device(id, '/pump/on'), durationSeconds ? { durationSeconds } : undefined);
export const pumpDeviceOff = (id) => request('POST', device(id, '/pump/off'));
export const pumpDeviceAuto = (id) => request('POST', device(id, '/pump/auto'));
export const getCommand = (id, commandId) => get(device(id, `/commands/${encodeURIComponent(commandId)}`));
