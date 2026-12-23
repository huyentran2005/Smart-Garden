import * as api from './api.js';
import * as garden from './garden.js';
import { $, setText, h } from './dom.js';
import { errorText, formatTime, NOTIFICATION_TITLES as TITLES } from './logic.js';
import { initPush, pushNew } from './push.js';

const targets = () => garden.getZones().filter((zone) => zone.deviceId);
const byDevice = new Map();
let refreshRound = 0;
let knownTargets = '';
let shown = '';

function itemsFor(kind) {
  return targets().flatMap((zone) => (byDevice.get(zone.deviceId)?.[kind] ?? [])
    .map((item) => ({ ...item, zone: zone.name, deviceId: zone.deviceId })))
    .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt));
}

function render() {
  const unread = itemsFor('unread');
  $('unread').hidden = unread.length === 0;
  setText('unread', unread.length >= 50 ? '50+' : String(unread.length));
  pushNew(unread);

  if (!garden.isLoaded()) {
    $('notification-list').replaceChildren(h('li', {}, 'Đang tải…'));
    return;
  }
  if (!targets().length) {
    shown = '';
    $('notification-list').replaceChildren(h('li', {}, 'Chưa có khu nào gán ESP32 nên chưa có thông báo.'));
    return;
  }
  if (!targets().some((zone) => byDevice.has(zone.deviceId))) {
    $('notification-list').replaceChildren(h('li', {}, 'Đang tải…'));
    return;
  }
  const items = $('unread-only').checked ? unread : itemsFor('items');
  const next = JSON.stringify(items);
  if (next === shown) return;
  shown = next;
  const rows = items.map((n) => h('li', { className: n.read ? '' : 'unread' },
    h('span', { className: 'grow' },
      h('strong', {}, `${TITLES[n.type] ?? n.type}, ${n.zone}, ${formatTime(n.createdAt)}`), n.message),
    !n.read && h('button', { type: 'button', textContent: 'Đánh dấu đã đọc', onclick: () => act(async () => [await api.readNotification(n.deviceId, n.id)]) })));
  $('notification-list').replaceChildren(...(rows.length ? rows : [h('li', {}, 'Không có thông báo nào.')]));
}

function showError(error) {
  setText('notification-message', error);
  $('notification-message').dataset.level = error ? 'critical' : '';
}

export function applyLiveNotifications({ deviceId, items, unread }) {
  if (!Array.isArray(items) || !Array.isArray(unread)) return;
  byDevice.set(deviceId, { items, unread });
  render();
}

export async function syncNotifications() {
  if (!garden.isLoaded()) return;
  const round = ++refreshRound;
  const results = await Promise.all(targets().map(async ({ deviceId }) => {
    const before = byDevice.get(deviceId);
    const [all, unread] = await Promise.all([api.getNotifications(deviceId, false), api.getNotifications(deviceId, true)]);
    return { deviceId, before, all, unread };
  }));
  if (round !== refreshRound) return;
  let error = '';
  for (const { deviceId, before, all, unread } of results) {
    if (byDevice.get(deviceId) !== before) continue;
    if (!all.ok || !unread.ok) {
      error = errorText(!all.ok ? all : unread);
    } else if (Array.isArray(all.body) && Array.isArray(unread.body)) {
      byDevice.set(deviceId, { items: all.body, unread: unread.body });
    }
  }
  showError(error);
  render();
}

async function act(send) {
  const responses = await send();
  await syncNotifications();
  const failed = responses.find((response) => !response.ok);
  if (failed) showError(errorText(failed));
}

export function refreshNotifications() {
  render();
  return syncNotifications();
}

export function initNotifications() {
  initPush(render);
  $('unread-only').addEventListener('change', render);
  $('btn-read-all').addEventListener('click', () => act(() => Promise.all(targets().map((zone) => api.readAllNotifications(zone.deviceId)))));
  garden.subscribe(() => {
    if (!garden.isLoaded()) return;
    const ids = targets().map((zone) => zone.deviceId).sort();
    const next = JSON.stringify(ids);
    if (next === knownTargets) return;
    knownTargets = next;
    for (const id of byDevice.keys()) {
      if (!ids.includes(id)) byDevice.delete(id);
    }
    shown = '';
    render();
    syncNotifications();
  });
}
