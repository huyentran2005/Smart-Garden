// Lịch tưới hằng tuần.
import * as api from './api.js';
import { $, setText, h } from './dom.js';
import { DAY_NAMES, describeNext, errorText, formatDuration } from './logic.js';
import * as garden from './garden.js';
import { bindPicker } from './picker.js';

let editing = null;
let shownZone = null;

const say = (text, level = '') => {
  setText('schedule-message', text);
  $('schedule-message').dataset.level = level;
};

// Mọi thao tác chạy trên khu đang chọn trong ô chọn khu (khu phải có ESP32).
const zoneId = () => garden.pickZone(true)?.id ?? null;

async function refreshNext(id) {
  const response = await api.getNextSchedule(id);
  const next = response.status === 200 ? response.body : null;
  setText('next-schedule', next ? describeNext(next)
    : response.status === 204 ? 'Chưa có lượt tưới nào được lên lịch.'
    : errorText(response));
  $('btn-skip').disabled = !next;
}

function resetForm() {
  editing = null;
  $('schedule-form').reset();
  setText('form-title', 'Thêm lịch tưới');
  setText('btn-save', 'Thêm lịch');
  $('btn-cancel').hidden = true;
}

function startEdit(s) {
  editing = s.id;
  for (const box of $('days').querySelectorAll('input')) box.checked = Number(box.value) === s.dayOfWeek;
  $('start-time').value = s.startTime.slice(0, 5);
  $('schedule-duration').value = s.durationSeconds;
  $('schedule-enabled').checked = s.enabled;
  setText('form-title', 'Sửa lịch tưới');
  setText('btn-save', 'Lưu thay đổi');
  $('btn-cancel').hidden = false;
  $('form-title').scrollIntoView({ block: 'center' });
}

// Gửi một thao tác, báo kết quả rồi tải lại danh sách.
async function act(send, success) {
  const id = zoneId();
  if (!id) { say('Hãy chọn một khu đã gán ESP32.', 'critical'); return false; }
  say('Đang gửi…');
  const response = await send(id);
  say(response.ok ? success : errorText(response), response.ok ? 'good' : 'critical');
  await refreshSchedules();
  if (response.ok) await garden.refreshGarden();
  return response.ok;
}

function row(s) {
  const button = (text, onclick, className = '') => h('button', { type: 'button', textContent: text, onclick, className });
  const skips = s.skippedDates.map((date) => button(
    `Hoàn tác bỏ qua ${date.split('-').reverse().join('/')}`,
    () => act((id) => api.undoSkip(id, s.id, date), 'Đã khôi phục lượt tưới.'),
  ));
  return h('li', { className: s.enabled ? '' : 'off' },
    h('span', { className: 'grow' },
      h('strong', {}, `${DAY_NAMES[s.dayOfWeek - 1]}, ${s.startTime.slice(0, 5)}`),
      `Tưới ${formatDuration(s.durationSeconds)}, ${s.enabled ? 'đang bật' : 'đang tắt'}`),
    ...skips,
    button(s.enabled ? 'Tắt' : 'Bật', () => act((id) => api.enableSchedule(id, s.id, !s.enabled), s.enabled ? 'Đã tắt lịch.' : 'Đã bật lịch.')),
    button('Sửa', () => startEdit(s)),
    button('Xóa', async () => {
      if (!confirm(`Xóa lịch ${DAY_NAMES[s.dayOfWeek - 1]} lúc ${s.startTime.slice(0, 5)}?`)) return;
      if (await act((id) => api.deleteSchedule(id, s.id), 'Đã xóa lịch.') && editing === s.id) resetForm();
    }, 'danger'),
  );
}

export async function refreshSchedules() {
  const id = zoneId();
  shownZone = id;
  const controls = ['btn-all-on', 'btn-all-off', 'btn-delete-all', 'btn-save', 'btn-skip'];
  if (!id) {
    setText('next-schedule', '');
    $('schedule-list').replaceChildren(h('li', {}, garden.isLoaded() ? 'Chưa có khu nào gán ESP32. Vào Khu vườn để gán thiết bị.' : 'Đang tải…'));
    for (const control of controls) $(control).disabled = true;
    return;
  }
  $('btn-save').disabled = false;
  refreshNext(id);
  const response = await api.getSchedules(id);
  if (!response.ok || !Array.isArray(response.body)) {
    $('schedule-list').replaceChildren(h('li', {}, errorText(response)));
    return;
  }
  const list = response.body;
  $('schedule-list').replaceChildren(...(list.length ? list.map(row) : [h('li', {}, 'Chưa có lịch nào. Thêm lịch ở khung phía trên.')]));
  for (const id of ['btn-all-on', 'btn-all-off', 'btn-delete-all']) $(id).disabled = !list.length;
}

export function initSchedules() {
  const render = bindPicker('pick-schedule', () => { resetForm(); refreshSchedules(); });
  // Khi dữ liệu khu tải xong hoặc khu đang chọn đổi thì tải lại lịch.
  garden.subscribe(() => { if (!$('page-lich-tuoi').hidden && zoneId() !== shownZone) refreshSchedules(); });
  render();
  $('days').append(...DAY_NAMES.map((name, i) => h('label', {}, h('input', { type: 'checkbox', value: String(i + 1) }), name)));
  // Khi sửa chỉ được chọn một ngày.
  $('days').addEventListener('change', (event) => {
    if (editing === null) return;
    for (const box of $('days').querySelectorAll('input')) box.checked = box === event.target;
  });
  $('schedule-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const days = [...$('days').querySelectorAll('input:checked')].map((b) => Number(b.value));
    if (!days.length) return say('Chọn ít nhất một ngày.', 'critical');
    const data = {
      startTime: $('start-time').value,
      durationSeconds: Number($('schedule-duration').value),
      enabled: $('schedule-enabled').checked,
    };
    const id = editing;
    $('btn-save').disabled = true;
    const ok = await act((zone) => (id === null
      ? api.createSchedule(zone, { ...data, daysOfWeek: days })
      : api.updateSchedule(zone, id, { ...data, dayOfWeek: days[0] })), id === null ? 'Đã thêm lịch.' : 'Đã lưu thay đổi.');
    $('btn-save').disabled = false;
    if (ok) resetForm();
  });
  $('btn-cancel').addEventListener('click', resetForm);
  $('btn-skip').addEventListener('click', () => act((id) => api.skipNext(id), 'Đã bỏ qua lượt tưới sắp tới.'));
  $('btn-all-on').addEventListener('click', () => act((id) => api.enableAll(id, true), 'Đã bật tất cả lịch.'));
  $('btn-all-off').addEventListener('click', () => act((id) => api.enableAll(id, false), 'Đã tắt tất cả lịch.'));
  $('btn-delete-all').addEventListener('click', async () => {
    if (confirm('Xóa toàn bộ lịch tưới? Không thể hoàn tác.') && await act((id) => api.deleteAllSchedules(id), 'Đã xóa toàn bộ lịch.')) resetForm();
  });
}
