// Đẩy thông báo của backend lên máy bằng Notification API của trình duyệt.
// Chỉ hoạt động khi trang web còn mở (kể cả khi đang ở tab khác hoặc đã thu nhỏ).
import { $, setText } from './dom.js';
import { NOTIFICATION_TITLES, pushState, unseenNotifications, notificationKey } from './logic.js';

const ENABLED = 'sg-push';
const SEEN = 'sg-push-seen';
const memory = new Map();

function load(key) {
  try { return localStorage.getItem(key) ?? memory.get(key); } catch { return memory.get(key); }
}
function save(key, value) {
  memory.set(key, value);
  try { localStorage.setItem(key, value); } catch { /* chỉ nhớ trong phiên này */ }
}
function seen() {
  try { return JSON.parse(load(SEEN)) ?? []; } catch { return []; }
}

const supported = () => 'Notification' in window && window.isSecureContext;
const state = () => pushState(supported(), supported() && Notification.permission, load(ENABLED) === '1');

function show(title, body, tag) {
  try {
    const popup = new Notification(`Smart Garden: ${title}`, { body, tag, icon: '/favicon.svg' });
    popup.onclick = () => { window.focus(); location.hash = '#thong-bao'; popup.close(); };
    return true;
  } catch {
    setText('push-state', 'Trình duyệt này không hiện được thông báo. Hãy dùng Chrome hoặc Edge trên máy tính.');
    return false;
  }
}

function render() {
  const s = state();
  setText('push-state', s.text);
  $('btn-push').hidden = !s.button;
  setText('btn-push', s.button);
  $('btn-push-test').hidden = !s.on;
}

// Nhận danh sách chưa đọc, chỉ đẩy những thông báo chưa từng đẩy.
export function pushNew(unread) {
  if (!state().on) return;
  const known = seen();
  const fresh = unseenNotifications(unread, known);
  if (!fresh.length) return;
  save(SEEN, JSON.stringify([...known, ...fresh.map(notificationKey)].slice(-200)));
  for (const n of fresh) show(`${NOTIFICATION_TITLES[n.type] ?? n.type}${n.zone ? `, ${n.zone}` : ''}`, n.message, notificationKey(n));
}

export function initPush(checkNow) {
  $('btn-push').addEventListener('click', async () => {
    if (state().on) {
      save(ENABLED, '0');
    } else {
      if (Notification.permission !== 'granted') await Notification.requestPermission();
      if (Notification.permission === 'granted') save(ENABLED, '1');
    }
    render();
    checkNow();
  });
  $('btn-push-test').addEventListener('click', () => show('Thử thông báo', 'Thông báo trên máy đang hoạt động.', 'sg-test'));
  // Quyền có thể được đổi trong cài đặt trình duyệt khi đang mở trang.
  document.addEventListener('visibilitychange', render);
  render();
}
