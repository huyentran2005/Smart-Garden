// Thông báo do backend tạo: hết nước, đất khô, lỗi thiết bị.
import * as api from './api.js';
import { $, setText, h } from './dom.js';
import { errorText, formatTime, NOTIFICATION_TITLES as TITLES } from './logic.js';
import { initPush, pushNew } from './push.js';

async function act(send) {
  const response = await send();
  setText('notification-message', response.ok ? '' : errorText(response));
  $('notification-message').dataset.level = response.ok ? '' : 'critical';
  await refreshNotifications();
}

export async function refreshUnread() {
  const response = await api.getNotifications(true);
  if (!response.ok || !Array.isArray(response.body)) return;
  const n = response.body.length;
  $('unread').hidden = n === 0;
  setText('unread', n >= 50 ? '50+' : String(n));
  pushNew(response.body);
}

let shown = '';
export async function refreshNotifications() {
  refreshUnread();
  const response = await api.getNotifications($('unread-only').checked);
  if (!response.ok || !Array.isArray(response.body)) {
    shown = '';
    $('notification-list').replaceChildren(h('li', {}, errorText(response)));
    return;
  }
  const next = JSON.stringify(response.body);
  if (next === shown) return;
  shown = next;
  const items = response.body.map((n) => h('li', { className: n.read ? '' : 'unread' },
    h('span', { className: 'grow' },
      h('strong', {}, `${TITLES[n.type] ?? n.type}, ${formatTime(n.createdAt)}`), n.message),
    !n.read && h('button', { type: 'button', textContent: 'Đánh dấu đã đọc', onclick: () => act(() => api.readNotification(n.id)) })));
  $('notification-list').replaceChildren(...(items.length ? items : [h('li', {}, 'Không có thông báo nào.')]));
}

export function initNotifications() {
  initPush(refreshUnread);
  $('unread-only').addEventListener('change', refreshNotifications);
  $('btn-read-all').addEventListener('click', () => act(api.readAllNotifications));
}
