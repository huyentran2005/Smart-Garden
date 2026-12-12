// Dữ liệu chung của các khu: số đo và trạng thái bơm của từng ESP32, dùng cho Tổng quan và Khu vườn.
import * as api from './api.js';
import { getZones } from './accounts.js';
import { ackText, errorText, normalizePump, normalizeReading } from './logic.js';

let entries = new Map(); // deviceId -> { reading, pump, message }
let selectedId = null;
let round = 0;
const listeners = new Set();
const pending = new Set();
const emit = () => listeners.forEach((fn) => fn());
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

export const allEntries = () => entries;
export const entry = (deviceId) => entries.get(deviceId);
export const isBusy = (deviceId) => pending.has(deviceId);
export const selected = () => selectedId;
export const select = (id) => { selectedId = id; };
export function subscribe(fn) { listeners.add(fn); }

async function load(deviceId) {
  const [latest, pump] = await Promise.all([api.getDeviceReading(deviceId), api.getDevicePump(deviceId)]);
  return {
    reading: latest.ok ? normalizeReading(latest.body) : null,
    pump: pump.ok ? normalizePump(pump.body) : null,
    message: latest.ok ? 'Thiết bị chưa gửi số đo.' : latest.status === 404 ? 'Backend chưa có dữ liệu cho thiết bị này.' : errorText(latest),
  };
}

export async function refreshGarden() {
  const current = ++round;
  const ids = [...new Set(getZones().map((z) => z.deviceId))];
  const results = await Promise.all(ids.map(async (id) => [id, await load(id)]));
  if (current !== round) return; // có lượt làm mới mới hơn
  entries = new Map(results);
  emit();
}

async function refreshDevice(deviceId) {
  round++;
  entries.set(deviceId, await load(deviceId));
  emit();
}

const SENDERS = {
  on: (id, seconds) => api.pumpDeviceOn(id, seconds),
  off: (id) => api.pumpDeviceOff(id),
  auto: (id) => api.pumpDeviceAuto(id),
};
const DONE = { on: 'Đã bật bơm.', off: 'Đã tắt bơm.', auto: 'Đã chuyển sang tưới tự động.' };

// Gửi lệnh tới đúng một thiết bị rồi chờ ESP32 trả lời. Trả { ok, text }.
export async function sendPump(deviceId, action, seconds, progress = () => {}) {
  if (pending.has(deviceId)) return { ok: false, text: 'Đang xử lý một lệnh khác cho thiết bị này.' };
  pending.add(deviceId);
  emit();
  try {
    progress('Đang gửi lệnh…');
    const sent = await SENDERS[action](deviceId, seconds);
    if (!sent.ok) return { ok: false, text: errorText(sent) };
    const commandId = sent.body?.commandId;
    if (commandId) {
      progress('Đã gửi, đang chờ thiết bị trả lời…');
      let answer = null;
      for (let i = 0; i < 30 && !answer; i++) {
        await sleep(1000);
        const response = await api.getCommand(deviceId, commandId);
        const status = response.ok ? response.body?.status : null;
        if (status === 'ACCEPTED' || status === 'REJECTED' || status === 'TIMEOUT') answer = response.body;
      }
      if (!answer) return { ok: false, text: 'Chưa nhận được phản hồi từ thiết bị. Hãy xem trạng thái bơm trước khi gửi lại.' };
      if (answer.status === 'TIMEOUT') return { ok: false, text: 'Thiết bị không phản hồi nên lệnh chưa được thực hiện.' };
      if (answer.status === 'REJECTED') return { ok: false, text: ackText(answer.code) };
    }
    return { ok: true, text: DONE[action] };
  } finally {
    pending.delete(deviceId);
    await refreshDevice(deviceId);
  }
}
