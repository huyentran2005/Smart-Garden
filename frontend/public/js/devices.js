// Trang Thiết bị ESP32: thêm thiết bị bằng mã (deviceId) vào tài khoản (POST /api/devices).
// Backend chưa có API đổi tên hay xóa thiết bị.
import { $, setText, h } from './dom.js';
import { STALE_AFTER_MS, errorText, relativeTime, validateDevice } from './logic.js';
import * as api from './api.js';
import * as garden from './garden.js';

let provisioningEnabled = false;
let changePassword;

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
      h('span', { className: 'device-status', 'data-online': String(!!zone && online) }, h('i', { 'aria-hidden': 'true' }), state),
      ...(provisioningEnabled && /^esp-[a-f0-9]{24}$/.test(d.id)
        ? [h('button', { type: 'button', onclick: () => changePassword(d.id) }, 'Cấp lại mật khẩu MQTT')]
        : []));
  });
  const message = garden.lastError() && !garden.isLoaded() ? garden.lastError() : garden.isLoaded() ? 'Chưa có thiết bị nào. Thêm ESP32 ở khung phía trên.' : 'Đang tải…';
  $('device-list').replaceChildren(...(items.length ? items : [h('li', {}, message)]));
}

export function initDevices() {
  garden.subscribe(refreshDevices);
  initProvisioning();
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

function initProvisioning() {
  const panel = $('provision-panel');
  const form = $('provision-form');
  const button = $('provision-submit');
  const configuration = $('provision-config');
  const fallback = $('provision-copy-fallback');
  const password = $('provision-password');
  const copyStatus = $('provision-copy-status');
  const result = $('provision-result');
  const message = $('provision-message');
  let copyText = '';

  api.getDeviceProvisioning().then((response) => {
    provisioningEnabled = response.ok && response.body?.enabled === true;
    panel.hidden = !provisioningEnabled;
    $('device-register-panel').hidden = provisioningEnabled;
    refreshDevices();
  });
  $('provision-close').addEventListener('click', () => {
    copyText = '';
    configuration.value = '';
    password.value = '';
    fallback.hidden = true;
    copyStatus.textContent = '';
    result.hidden = true;
    button.disabled = false;
    message.textContent = '';
    button.focus();
  });
  $('provision-copy').addEventListener('click', async () => {
    try {
      await navigator.clipboard.writeText(copyText);
      if (result.hidden) return;
      fallback.hidden = true;
      configuration.value = '';
      copyStatus.dataset.level = 'good';
      copyStatus.textContent = 'Đã sao chép cấu hình.';
    } catch {
      if (result.hidden) return;
      configuration.value = copyText;
      fallback.hidden = false;
      configuration.focus();
      configuration.select();
      delete copyStatus.dataset.level;
      copyStatus.textContent = 'Dùng chức năng sao chép của thiết bị để sao chép phần đã chọn.';
    }
  });
  async function issue(request, progress) {
    if (button.disabled) return;
    button.disabled = true;
    message.textContent = progress;
    const response = await request();
    if (!response.ok) {
      button.disabled = false;
      message.textContent = errorText(response);
      return;
    }
    const { deviceId, mqttHost, mqttPort, mqttUsername, mqttPassword } = response.body;
    copyText = [
      `Device ID: ${deviceId}`, `Broker: ${mqttHost}`, `Cổng: ${mqttPort}`,
      `Username: ${mqttUsername}`, `Mật khẩu: ${mqttPassword}`,
    ].join('\n');
    setText('provision-device-id', deviceId);
    setText('provision-endpoint', `${mqttHost}:${mqttPort}`);
    password.value = mqttPassword;
    result.hidden = false;
    form.reset();
    message.textContent = '';
    $('provision-title').focus();
    await garden.refreshGarden();
  }
  changePassword = (id) => {
    if (!button.disabled && confirm('Cấp lại mật khẩu MQTT? ESP32 cần nhập mật khẩu mới để kết nối lại.')) {
      issue(() => api.rotateDevicePassword(id), 'Đang cấp lại mật khẩu MQTT…');
    }
  };
  form.addEventListener('submit', (event) => {
    event.preventDefault();
    const name = $('provision-name').value.trim();
    if (!name) {
      message.textContent = 'Nhập tên thiết bị.';
      return;
    }
    issue(() => api.provisionDevice(name), 'Đang cấp tài khoản MQTT…');
  });
}
