// Thông báo do backend tạo theo từng ESP32: hết nước, đất khô, lỗi thiết bị. Gom thông báo của mọi thiết bị trong tài khoản.
import * as api from './api.js';
import * as garden from './garden.js';
import { $, setText, h } from './dom.js';
import { errorText, formatTime, NOTIFICATION_TITLES as TITLES } from './logic.js';
import { initPush, pushNew } from './push.js';

// Chỉ hỏi những ESP32 đang gán cho khu, vì cảnh báo của khu mới có người cần xem.
const targets = () => garden.getZones().filter((z) => z.deviceId);

async function collect(unreadOnly) {
  const results = await Promise.all(targets().map(async (zone) => ({ zone, response: await api.getNotifications(zone.deviceId, unreadOnly) })));
  const failed = results.find((r) => !r.response.ok || !Array.isArray(r.response.body));
  const items = results.flatMap(({ zone, response }) => (Array.isArray(response.body)
    ? response.body.map((n) => ({ ...n, zone: zone.name, deviceId: zone.deviceId })) : []))
    .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt));
  return { items, error: failed ? errorText(failed.response) : '' };
}

async function act(send) {
  const responses = await send();
  const failed = responses.find((r) => !r.ok);
  setText('notification-message', failed ? errorText(failed) : '');
  $('notification-message').dataset.level = failed ? 'critical' : '';
  await refreshNotifications();
}

export async function refreshUnread() {
  if (!garden.isLoaded()) return;
  const { items, error } = await collect(true);
  if (error && !items.length) return;
  const n = items.length;
  $('unread').hidden = n === 0;
  setText('unread', n >= 50 ? '50+' : String(n));
  pushNew(items);
}

let shown = '';
export async function refreshNotifications() {
  if (!garden.isLoaded()) { $('notification-list').replaceChildren(h('li', {}, 'Đang tải…')); return; }
  refreshUnread();
  if (!targets().length) {
    shown = '';
    $('notification-list').replaceChildren(h('li', {}, 'Chưa có khu nào gán ESP32 nên chưa có thông báo.'));
    return;
  }
  const { items, error } = await collect($('unread-only').checked);
  setText('notification-message', error);
  $('notification-message').dataset.level = error ? 'critical' : '';
  const next = JSON.stringify(items);
  if (next === shown) return;
  shown = next;
  const rows = items.map((n) => h('li', { className: n.read ? '' : 'unread' },
    h('span', { className: 'grow' },
      h('strong', {}, `${TITLES[n.type] ?? n.type}, ${n.zone}, ${formatTime(n.createdAt)}`), n.message),
    !n.read && h('button', { type: 'button', textContent: 'Đánh dấu đã đọc', onclick: () => act(async () => [await api.readNotification(n.deviceId, n.id)]) })));
  $('notification-list').replaceChildren(...(rows.length ? rows : [h('li', {}, 'Không có thông báo nào.')]));
}

export function initNotifications() {
  initPush(refreshUnread);
  $('unread-only').addEventListener('change', refreshNotifications);
  $('btn-read-all').addEventListener('click', () => act(() => Promise.all(targets().map((z) => api.readAllNotifications(z.deviceId)))));
}
