// Dữ liệu chung: khu vườn (backend gọi là garden), thiết bị, số đo và trạng thái bơm. Dùng cho mọi trang.
import * as api from './api.js';
import { getPlants, savePlant } from './accounts.js';
import { commandOutcome, errorText, normalizeDevices, normalizeGardens } from './logic.js';

let zones = [];
let devices = [];
let entries = new Map(); // deviceId -> { reading, pump }
let selectedId = null;
let loadError = '';
let loaded = false;
let round = 0;
let liveVersion = 0;
const liveGardens = new Map();
const listeners = new Set();
const pending = new Map(); // khu -> lệnh đang chờ; lệnh tắt có thể thay thế lệnh khác
const emit = () => listeners.forEach((fn) => fn());
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

export const getZones = () => zones;
export const getDevices = () => devices;
export const allEntries = () => entries;
export const entry = (deviceId) => entries.get(deviceId);
export const isBusy = (gardenId) => pending.has(gardenId);
export const isStopping = (gardenId) => pending.get(gardenId)?.action === 'off';
export const isLoaded = () => loaded;
export const lastError = () => loadError;
export const selected = () => selectedId;
export const select = (id) => { selectedId = id; };
export function subscribe(fn) { listeners.add(fn); }

export function applyLiveGarden(raw) {
  const [update] = normalizeGardens([raw], getPlants());
  if (!update?.deviceId || !update.snapshot) return;
  liveGardens.set(update.id, { version: ++liveVersion, update });
  const zone = zones.find((item) => item.id === update.id && item.deviceId === update.deviceId);
  if (!zone) return;
  zone.snapshot = update.snapshot;
  updateEntry(zone);
  emit();
}

function updateEntry(zone) {
  const { reading, pump } = zone.snapshot;
  entries.set(zone.deviceId, {
    reading,
    pump,
    message: reading ? '' : 'ESP32 chưa gửi số đo nào cho khu này.',
  });
}

// Khu đang chọn, nếu chưa chọn hoặc khu đã biến mất thì lấy khu đầu tiên thỏa điều kiện.
export function pickZone(needDevice = false) {
  const ok = (z) => !needDevice || z.deviceId;
  return zones.find((z) => z.id === selectedId && ok(z)) ?? zones.find(ok) ?? null;
}

export async function refreshGarden() {
  const current = ++round;
  const version = liveVersion;
  const [gardens, owned] = await Promise.all([api.getGardens(), api.getDevices()]);
  if (current !== round) return; // có lượt làm mới mới hơn
  if (!gardens.ok || !Array.isArray(gardens.body)) {
    loadError = errorText(gardens);
    emit();
    return false;
  }
  loadError = '';
  loaded = true;
  zones = normalizeGardens(gardens.body, getPlants());
  if (owned.ok) devices = normalizeDevices(owned.body);
  entries = new Map();
  for (const zone of zones) {
    const live = liveGardens.get(zone.id);
    if (live?.version > version && live.update.deviceId === zone.deviceId) zone.snapshot = live.update.snapshot;
    if (zone.snapshot) updateEntry(zone);
  }
  for (const id of liveGardens.keys()) {
    if (!zones.some((zone) => zone.id === id)) liveGardens.delete(id);
  }
  if (!zones.some((z) => z.id === selectedId)) selectedId = zones[0]?.id ?? null;
  emit();
}

// Thêm ESP32 vào tài khoản. Trả chuỗi lỗi hoặc ''.
export async function addDevice(id, name) {
  const response = await api.addDevice(id, name);
  if (!response.ok) return errorText(response);
  await refreshGarden();
  return '';
}

// Tạo khu, nhớ loại cây, gán ESP32 nếu có chọn. Trả { error, warning, id }.
export async function addZone({ name, plant, deviceId }) {
  const created = await api.createGarden(name);
  const id = created.ok && Number.isSafeInteger(created.body?.id) ? String(created.body.id) : null;
  if (!id) return { error: errorText(created) };
  savePlant(id, plant);
  let warning = '';
  if (deviceId) {
    const assigned = await api.assignDevice(id, deviceId);
    if (!assigned.ok) warning = `Đã tạo khu nhưng chưa gán được ESP32: ${errorText(assigned)}`;
  }
  selectedId = id;
  await refreshGarden();
  return { error: '', warning, id };
}

export async function assignZoneDevice(gardenId, deviceId) {
  const response = await api.assignDevice(gardenId, deviceId);
  await refreshGarden();
  return response.ok ? '' : errorText(response);
}

export function setPlant(gardenId, plant) {
  savePlant(gardenId, plant);
  zones = zones.map((z) => (z.id === gardenId ? { ...z, plant } : z));
  emit();
}

const SENDERS = {
  on: (id, seconds) => api.pumpOn(id, seconds),
  off: (id) => api.pumpOff(id),
  auto: (id) => api.pumpAuto(id),
};
const DONE = { on: 'Đã bật bơm.', off: 'Đã tắt bơm.', auto: 'Đã chuyển sang tưới tự động.' };

// Gửi lệnh tới ESP32 của một khu rồi chờ nó trả lời (backend gửi lại tối đa 3 lần trong khoảng 25 giây).
export async function sendPump(gardenId, action, seconds, progress = () => {}) {
  if (pending.has(gardenId) && (action !== 'off' || pending.get(gardenId).action === 'off')) return { ok: false, text: 'Đang xử lý một lệnh khác cho khu này.' };
  const request = { action };
  pending.set(gardenId, request);
  emit();
  try {
    progress('Đang gửi lệnh…');
    const sent = await SENDERS[action](gardenId, seconds);
    if (!sent.ok) return { ok: false, text: errorText(sent) };
    const commandId = sent.body?.commandId;
    let outcome = commandOutcome(sent.body);
    if (!outcome && commandId) {
      progress('Đã gửi, đang chờ thiết bị trả lời…');
      for (let i = 0; i < 40 && !outcome; i++) {
        await sleep(1000);
        if (pending.get(gardenId) !== request) return { ok: false, text: 'Lệnh trước đã được thay bằng lệnh tắt bơm.' };
        const response = await api.getCommand(gardenId, commandId);
        outcome = response.ok ? commandOutcome(response.body) : null;
        if (response.status === 401) break;
      }
    }
    if (!outcome) return { ok: false, text: 'Chưa nhận được phản hồi từ thiết bị. Hãy xem trạng thái bơm trước khi gửi lại.' };
    return outcome.ok ? { ok: true, text: DONE[action] } : outcome;
  } finally {
    if (pending.get(gardenId) === request) pending.delete(gardenId);
    await refreshGarden();
  }
}
