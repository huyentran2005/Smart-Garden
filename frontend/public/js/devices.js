// Trang Thiết bị ESP32: thêm thiết bị bằng mã (deviceId) rồi gán cho khu vườn.
import * as api from './api.js';
import { $, setText, h } from './dom.js';
import { STALE_AFTER_MS, normalizeReading, relativeTime, validateDevice } from './logic.js';
import { getDevices, saveDevices, getZones } from './accounts.js';

let armed = null;

async function status(device) {
  const response = await api.getDeviceReading(device.id);
  const reading = response.ok ? normalizeReading(response.body) : null;
  if (!reading) return response.status === 404 || response.ok ? 'Chưa nhận được dữ liệu' : 'Không lấy được trạng thái';
  return Date.now() - reading.time < STALE_AFTER_MS ? 'Đang gửi dữ liệu' : `Mất kết nối, số đo cuối ${relativeTime(reading.time, Date.now())}`;
}

export async function refreshDevices() {
  if ($('page-thiet-bi').hidden) return;
  const devices = getDevices();
  const zones = getZones();
  const items = devices.map((d) => {
    const used = zones.filter((z) => z.deviceId === d.id).map((z) => z.name);
    const state = h('span', {}, 'Đang kiểm tra…');
    status(d).then((text) => { state.textContent = text; });
    return h('li', {},
      h('span', { className: 'grow' }, h('strong', {}, d.name), d.id, state, used.length ? `Đang dùng cho: ${used.join(', ')}` : 'Chưa gán cho khu nào'),
      h('button', { type: 'button', textContent: 'Đổi tên', onclick: () => rename(d) }),
      h('button', { type: 'button', className: 'danger', textContent: armed === d.id ? 'Bấm lần nữa để xóa' : 'Xóa', onclick: () => remove(d, used) }));
  });
  $('device-list').replaceChildren(...(items.length ? items : [h('li', {}, 'Chưa có thiết bị nào. Thêm ESP32 ở khung phía trên.')]));
}

function rename(device) {
  const name = prompt('Tên mới của thiết bị', device.name)?.trim();
  if (!name) return;
  saveDevices(getDevices().map((d) => (d.id === device.id ? { ...d, name: name.slice(0, 60) } : d)));
  refreshDevices();
}

function remove(device, used) {
  if (used.length) { setText('device-message', `Không xóa được: thiết bị đang dùng cho ${used.join(', ')}. Hãy xóa hoặc đổi khu đó trước.`); return; }
  if (armed !== device.id) { armed = device.id; refreshDevices(); return; }
  armed = null;
  saveDevices(getDevices().filter((d) => d.id !== device.id));
  setText('device-message', 'Đã xóa thiết bị.');
  refreshDevices();
}

export function initDevices() {
  $('device-form').addEventListener('submit', (event) => {
    event.preventDefault();
    const device = { id: $('device-id').value.trim(), name: $('device-name').value.trim() };
    const devices = getDevices();
    const error = validateDevice(device, devices);
    setText('device-message', error);
    $('device-message').dataset.level = error ? 'critical' : '';
    if (error) return;
    saveDevices([...devices, { id: device.id, name: device.name.slice(0, 60) }]);
    $('device-form').reset();
    setText('device-message', `Đã thêm ${device.name}. Vào Khu vườn, bấm + để gán thiết bị cho một khu.`);
    $('device-message').dataset.level = 'good';
    refreshDevices();
  });
}
