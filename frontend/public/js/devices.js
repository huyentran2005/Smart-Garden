// Trang Thiết bị ESP32: thêm thiết bị bằng mã (deviceId) vào tài khoản (POST /api/devices).
// Backend chưa có API đổi tên hay xóa thiết bị.
import { $, setText, h } from './dom.js';
import { STALE_AFTER_MS, relativeTime, validateDevice } from './logic.js';
import * as garden from './garden.js';

export function refreshDevices() {
  if ($('page-thiet-bi').hidden) return;
  const zones = garden.getZones();
  const items = garden.getDevices().map((d) => {
    const zone = zones.find((z) => z.deviceId === d.id);
    const reading = garden.entry(d.id)?.reading;
    const state = !zone ? 'Chưa gán cho khu nào, nên chưa xem được số đo.'
      : !reading ? 'Chưa nhận được dữ liệu'
        : Date.now() - reading.time < STALE_AFTER_MS ? 'Đang gửi dữ liệu' : `Mất kết nối, số đo cuối ${relativeTime(reading.time, Date.now())}`;
    return h('li', {},
      h('span', { className: 'grow' }, h('strong', {}, d.name), d.id, state, zone ? `Đang dùng cho: ${zone.name}` : ''));
  });
  const message = garden.lastError() && !garden.isLoaded() ? garden.lastError() : garden.isLoaded() ? 'Chưa có thiết bị nào. Thêm ESP32 ở khung phía trên.' : 'Đang tải…';
  $('device-list').replaceChildren(...(items.length ? items : [h('li', {}, message)]));
}

export function initDevices() {
  garden.subscribe(refreshDevices);
  $('device-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const device = { id: $('device-id').value.trim(), name: $('device-name').value.trim() };
    const error = validateDevice(device, garden.getDevices());
    const say = (text, level) => { setText('device-message', text); $('device-message').dataset.level = level; };
    if (error) return say(error, 'critical');
    $('device-add').disabled = true;
    say('Đang thêm…', '');
    const failed = await garden.addDevice(device.id, device.name);
    $('device-add').disabled = false;
    if (failed) return say(failed, 'critical');
    $('device-form').reset();
    say(`Đã thêm ${device.name}. Vào Khu vườn, bấm + để gán thiết bị cho một khu.`, 'good');
  });
}
