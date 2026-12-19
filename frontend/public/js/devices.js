// Trang Thiết bị ESP32: thêm thiết bị bằng mã (deviceId) vào tài khoản (POST /api/devices).
// Backend chưa có API đổi tên hay xóa thiết bị.
import { $, setText, h } from './dom.js';
import { STALE_AFTER_MS, relativeTime, validateDevice } from './logic.js';
import * as garden from './garden.js';

export function refreshDevices() {
  if ($('page-thiet-bi').hidden) return;
  const zones = garden.getZones();
  setText('device-count', `${garden.getDevices().length} thiết bị`);
  const items = garden.getDevices().map((d) => {
    const zone = zones.find((z) => z.deviceId === d.id);
    const reading = garden.entry(d.id)?.reading;
    const online = !!reading && Date.now() - reading.time < STALE_AFTER_MS;
    const state = !zone ? 'Chưa gán khu'
      : !reading ? 'Chưa nhận được dữ liệu'
        : Date.now() - reading.time < STALE_AFTER_MS ? 'Đang gửi dữ liệu' : `Mất kết nối, số đo cuối ${relativeTime(reading.time, Date.now())}`;
    return h('li', { className: 'device-card' },
      h('span', { className: 'device-chip', 'aria-hidden': 'true' }, 'ESP', h('small', {}, '32')),
      h('div', { className: 'grow device-info' }, h('strong', {}, d.name), h('code', { className: 'device-code' }, d.id),
        h('span', { className: 'device-zone' }, zone ? `Khu vườn · ${zone.name}` : 'Chưa gán vào khu vườn')),
      h('span', { className: 'device-status', 'data-online': String(!!zone && online) }, h('i', { 'aria-hidden': 'true' }), state));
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
