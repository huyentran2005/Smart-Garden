// Tài khoản, thiết bị và khu vườn GIẢ LẬP: lưu trong trình duyệt.
// Khi backend có /api/auth, /api/devices, /api/zones thì thay phần ruột của file này,
// các trang khác chỉ gọi các hàm xuất ra ở đây.
import { sanitizeDevices, sanitizeZones } from './logic.js';

const memory = new Map();
const get = (key) => { try { return localStorage.getItem(key); } catch { return memory.get(key) ?? null; } };
const set = (key, value) => {
  memory.set(key, value);
  try { localStorage.setItem(key, value); } catch { /* chỉ nhớ trong phiên này */ }
};
const del = (key) => { memory.delete(key); try { localStorage.removeItem(key); } catch { /* bỏ qua */ } };
const json = (key) => { try { return JSON.parse(get(key)); } catch { return null; } };

const hex = (buffer) => [...new Uint8Array(buffer)].map((b) => b.toString(16).padStart(2, '0')).join('');
async function hash(password, salt) {
  if (!globalThis.crypto?.subtle) throw new Error('Trình duyệt không hỗ trợ. Mở web bằng http://localhost hoặc https.');
  return hex(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`${salt}:${password}`)));
}
const users = () => (Array.isArray(json('sg-users')) ? json('sg-users') : []);

export const currentUser = () => {
  const name = get('sg-session');
  return name && users().some((u) => u.username === name) ? name : null;
};

export async function register(username, password) {
  if (users().some((u) => u.username.toLowerCase() === username.toLowerCase())) return 'Tên đăng nhập đã có người dùng.';
  try {
    const salt = hex(crypto.getRandomValues(new Uint8Array(8)));
    set('sg-users', JSON.stringify([...users(), { username, salt, hash: await hash(password, salt) }]));
  } catch (error) { return error.message; }
  set('sg-session', username);
  return '';
}

export async function login(username, password) {
  const user = users().find((u) => u.username.toLowerCase() === username.toLowerCase());
  try {
    if (!user || user.hash !== await hash(password, user.salt)) return 'Sai tên đăng nhập hoặc mật khẩu.';
  } catch (error) { return error.message; }
  set('sg-session', user.username);
  return '';
}

export const logout = () => del('sg-session');

// Dữ liệu riêng từng tài khoản.
const key = (kind) => `sg-${kind}:${currentUser()}`;
export const getDevices = () => sanitizeDevices(json(key('devices')));
export const saveDevices = (list) => set(key('devices'), JSON.stringify(list));
export const getZones = () => sanitizeZones(json(key('zones')));
export const saveZones = (list) => set(key('zones'), JSON.stringify(list));
