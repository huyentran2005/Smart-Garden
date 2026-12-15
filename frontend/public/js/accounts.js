// Phiên đăng nhập (JWT của backend) và dữ liệu nhớ trong trình duyệt.
import { sessionValid } from './logic.js';

const memory = new Map();
const get = (key) => { try { return localStorage.getItem(key); } catch { return memory.get(key) ?? null; } };
const set = (key, value) => {
  memory.set(key, value);
  try { localStorage.setItem(key, value); } catch { /* chỉ nhớ trong phiên này */ }
};
const del = (key) => { memory.delete(key); try { localStorage.removeItem(key); } catch { /* bỏ qua */ } };
const json = (key) => { try { return JSON.parse(get(key)); } catch { return null; } };

export function session() {
  const saved = json('sg-session');
  if (sessionValid(saved)) return saved;
  if (saved) del('sg-session');
  return null;
}
export const saveSession = (value) => set('sg-session', JSON.stringify(value));
export const clearSession = () => del('sg-session');
export const currentUser = () => session()?.email ?? null;
export const token = () => session()?.token ?? null;

// Backend chưa lưu loại cây, nên nhớ theo tài khoản và mã khu.
const plantsKey = () => `sg-plants:${currentUser()}`;
export function getPlants() {
  const saved = json(plantsKey());
  return saved && typeof saved === 'object' && !Array.isArray(saved) ? saved : {};
}
export const savePlant = (gardenId, plant) => set(plantsKey(), JSON.stringify({ ...getPlants(), [gardenId]: plant }));
