// Khu vườn 3D: mỗi khu là một luống gắn với một ESP32 và một loại cây.
import * as garden from './garden.js';
import { $, setText, h } from './dom.js';
import {
  PLANTS, MAX_ZONES, DEVICE_STOP_NAMES, PUMP_MODE_NAMES, format, formatDuration, pumpRemaining, relativeTime,
  soilColor, soilState, validateZone, zonePumpControls, zoneState,
} from './logic.js';

const SVG = 'http://www.w3.org/2000/svg';
let zones = [];
let selected = null;
let devices = [];
let editing = null; // id khu đang sửa, null là thêm mới
let refs = new Map();
let signature = '';

const plantName = (zone) => PLANTS[zone.plant]?.name ?? 'Chưa chọn loại cây';
const sign = (list) => list.map((z) => `${z.id}|${z.name}|${z.plant}|${z.deviceId}`).join(';');

// ---- Hình cây (SVG đơn giản, mỗi loại một dáng) ----
const stem = ['path', { d: 'M20 48 V20', stroke: '#3f7d34', 'stroke-width': 3, fill: 'none', 'stroke-linecap': 'round' }];
const leaf = (cx, cy, rx, ry, rot, fill = '#4caf50') => ['ellipse', { cx, cy, rx, ry, fill, transform: `rotate(${rot} ${cx} ${cy})` }];
const SHAPES = {
  'rau-muong': [stem, leaf(12, 24, 4, 11, -30), leaf(28, 22, 4, 11, 30), leaf(20, 12, 4, 10, 0, '#5dbb63'), leaf(14, 38, 3.5, 8, -40), leaf(26, 38, 3.5, 8, 40)],
  'xa-lach': [leaf(10, 36, 7, 11, -35, '#7ccf6b'), leaf(30, 36, 7, 11, 35, '#7ccf6b'), leaf(20, 30, 8, 13, 0, '#95db7e'), leaf(14, 40, 6, 8, -15, '#5dbb63'), leaf(26, 40, 6, 8, 15, '#5dbb63')],
  'ca-chua': [stem, leaf(10, 26, 7, 4, -20, '#3f9b45'), leaf(30, 18, 7, 4, 20, '#3f9b45'), ['circle', { cx: 12, cy: 36, r: 5, fill: '#e53935' }], ['circle', { cx: 28, cy: 32, r: 5, fill: '#e53935' }], ['circle', { cx: 21, cy: 14, r: 4, fill: '#ef6c5b' }]],
  'ot': [stem, leaf(11, 22, 7, 4, -25, '#3f9b45'), leaf(29, 16, 7, 4, 25, '#3f9b45'), leaf(11, 36, 3, 8, 15, '#d32f2f'), leaf(29, 32, 3, 8, -15, '#f4511e')],
  none: [stem, leaf(12, 28, 6, 4, -25, '#7ccf6b'), leaf(28, 24, 6, 4, 25, '#7ccf6b')],
  'hoa-hong': [stem, leaf(11, 34, 7, 4, -25, '#3f9b45'), leaf(29, 30, 7, 4, 25, '#3f9b45'), ['circle', { cx: 20, cy: 14, r: 9, fill: '#e91e63' }], ['circle', { cx: 20, cy: 14, r: 5.5, fill: '#f06292' }], ['circle', { cx: 20, cy: 14, r: 2.2, fill: '#ad1457' }]],
};

function plantSvg(key) {
  const svg = document.createElementNS(SVG, 'svg');
  svg.setAttribute('viewBox', '0 0 40 50');
  svg.setAttribute('aria-hidden', 'true');
  for (const [tag, attrs] of SHAPES[key] ?? SHAPES.none) {
    const node = document.createElementNS(SVG, tag);
    for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, v);
    svg.append(node);
  }
  return svg;
}

// ---- Cảnh 3D ----
const SPOTS = [[22, 24], [66, 22], [26, 66], [68, 68]];

function bed(zone) {
  const soil = h('div', { className: 'soil-top' }, ...[0, 1].map((i) => h('span', { className: 'water-ripple', style: `--i:${i}`, 'aria-hidden': 'true' })));
  const plants = SPOTS.map(([x, y]) => h('div', { className: 'plant' }, plantSvg(zone.plant)));
  plants.forEach((p, i) => p.style.cssText = `left:${SPOTS[i][0]}%;top:${SPOTS[i][1]}%`);
  const label = h('div', { className: 'tag' });
  const rain = h('div', { className: 'rain', hidden: true, 'aria-hidden': 'true' }, ...Array.from({ length: 18 }, (_, i) => h('span', { style: `--x:${(i * 37) % 100}%;--delay:${-i * .13}s;--speed:${.65 + (i % 4) * .1}s` })));
  const watering = h('span', { className: 'watering-label', hidden: true }, 'Đang tưới');
  const button = h('button', {
    type: 'button', className: 'bed', onclick: () => select(zone.id),
  }, soil, ...['n', 'e', 's', 'w'].map((d) => h('i', { className: `side side-${d}` })), ...plants, rain, h('div', { className: 'tag-wrap' }, label, watering));
  refs.set(zone.id, { button, soil, plants, label, rain, watering });
  return button;
}

function addTile() {
  const full = zones.length >= MAX_ZONES;
  return h('button', {
    type: 'button', className: 'bed add', disabled: full, title: full ? `Tối đa ${MAX_ZONES} khu` : 'Thêm khu',
    'aria-label': full ? `Đã đủ ${MAX_ZONES} khu` : 'Thêm khu mới', onclick: () => openDialog(null),
  }, h('div', { className: 'soil-top' }), h('div', { className: 'tag-wrap' }, h('div', { className: 'plus' }, '+'), h('span', { className: 'plus-caption' }, 'Thêm khu')));
}

function buildScene() {
  refs = new Map();
  $('board').replaceChildren(...zones.map(bed), addTile());
  const rows = Math.ceil((zones.length + 1) / 3);
  $('board').style.setProperty('--rows', String(rows));
  $('board').style.setProperty('--cols', String(Math.min(3, zones.length + 1)));
  paintEmpty();
  paint();
}

function paintEmpty() {
  setText('zone-empty', garden.lastError() && !garden.isLoaded() ? garden.lastError()
    : !garden.isLoaded() ? 'Đang tải khu vườn…'
      : zones.length ? '' : 'Chưa có khu nào. Bấm + để thêm khu đầu tiên.');
}

// Nhận dữ liệu mới từ garden.js: dựng lại cảnh nếu danh sách khu đổi, nếu không chỉ vẽ lại màu và số.
function update() {
  zones = garden.getZones();
  if (!zones.some((z) => z.id === selected)) selected = garden.selected();
  if (sign(zones) !== signature) { signature = sign(zones); buildScene(); } else { paintEmpty(); paint(); }
}

function status(zone) {
  const entry = garden.entry(zone.deviceId);
  return { entry, ...zoneState(zone, entry) };
}

function paint() {
  for (const zone of zones) {
    const r = refs.get(zone.id);
    if (!r) continue;
    const { reading, online, advice, running, controlOnline } = status(zone);
    r.button.dataset.state = !zone.deviceId || !reading ? 'unknown' : online ? advice.key : 'offline';
    r.button.dataset.selected = String(zone.id === selected);
    r.button.setAttribute('aria-pressed', String(zone.id === selected));
    r.button.setAttribute('aria-label', `${zone.name}, ${plantName(zone)}, ${reading ? `đất ${format(reading.soil, 0)}%` : 'chưa có số đo'}`);
    r.soil.style.background = soilColor(online ? reading?.soil : null);
    r.button.dataset.running = String(controlOnline && running);
    r.rain.hidden = !(controlOnline && running);
    r.watering.hidden = !(controlOnline && running);
    r.label.textContent = `${zone.name} · ${!zone.deviceId ? 'chưa có ESP32' : reading && online ? `${format(reading.soil, 0)}%` : reading ? 'mất kết nối' : '–'}`;
  }
  paintDetail();
}

// ---- Bảng chi tiết khu đang chọn ----
function paintDetail() {
  const zone = zones.find((z) => z.id === selected);
  $('zone-detail').hidden = !zone;
  if (!zone) return;
  const { entry, reading, online, controlOnline, advice, running, water } = status(zone);
  const device = garden.getDevices().find((d) => d.id === zone.deviceId);
  setText('zd-title', zone.name);
  setText('zd-sub', `${plantName(zone)} · ${!zone.deviceId ? 'Chưa gán ESP32' : `${device?.name && device.name !== zone.deviceId ? `${device.name} · ` : ''}${zone.deviceId}`}`);
  setText('zd-soil', reading ? format(reading.soil) : '–');
  setText('zd-temp', reading ? format(reading.temperature) : '–');
  setText('zd-air', reading ? format(reading.airHumidity) : '–');
  setText('zd-light', reading ? format(reading.light, 0) : '–');
  setText('zd-pump', !controlOnline ? '–' : running ? 'Đang bơm' : 'Đang tắt');
  setText('zd-water', !controlOnline ? '–' : water === false ? 'Hết nước' : water ? 'Còn nước' : 'Không rõ');
  const state = !zone.deviceId ? { text: 'Khu này chưa có ESP32 nên chưa có số đo. Bấm "Sửa" để gán thiết bị.' }
    : !reading ? { text: entry?.message || 'Đang tải số đo…' }
    : !online ? { text: `Thiết bị không gửi dữ liệu mới. Số đo cuối ${relativeTime(reading.time, Date.now())}.` }
      : { text: `${soilState(reading.soil).text}. ${advice.text}.` };
  setText('zd-advice', state.text);
  $('zd-advice').dataset.level = !zone.deviceId || !reading || !online || advice.key !== 'good' ? 'warning' : 'good';
  paintPump(zone);
}

// ---- Điều khiển bơm của khu đang chọn ----
let resultTimer;
function showResult(text, level = '', clearAfter = 0) {
  clearTimeout(resultTimer);
  setText('zp-result', text);
  $('zp-result').dataset.level = level;
  if (clearAfter) resultTimer = setTimeout(() => showResult(''), clearAfter);
}

function paintPump(zone) {
  const state = status(zone);
  $('zone-detail').dataset.running = String(state.controlOnline && state.running);
  const busy = garden.isBusy(zone.id);
  const left = pumpRemaining(state);
  setText('zp-state', !zone.deviceId ? 'Khu chưa có ESP32 nên chưa điều khiển được bơm.' : !state.controlOnline ? 'Chưa có trạng thái bơm mới. Vẫn có thể gửi lệnh Tắt; cần ESP32 kết nối để xác nhận.'
    : state.running ? `Đang bơm${left === null ? '' : `, còn ${formatDuration(left)}`}` : 'Bơm đang tắt');
  const mode = PUMP_MODE_NAMES[state.pump?.mode];
  const stop = !state.running && state.controlOnline ? DEVICE_STOP_NAMES[state.pump?.stopReason] : null;
  setText('zp-mode', state.controlOnline ? [mode && `Chế độ: ${mode}`, stop && `Lần trước: ${stop}`, state.water === false && 'Bình hết nước'].filter(Boolean).join(' · ') : '');
  const can = zonePumpControls(state, busy);
  $('zp-on').disabled = !can.on;
  $('zp-off').disabled = !can.off || garden.isStopping(zone.id);
  $('zp-auto').disabled = !can.auto;
  $('zp-duration').disabled = !can.on;
}

let commandRound = 0;
async function command(action) {
  const zone = zones.find((z) => z.id === selected);
  if (!zone) return;
  const round = ++commandRound;
  const seconds = action === 'on' ? Number($('zp-duration').value) || null : null;
  const result = await garden.sendPump(zone.id, action, seconds, (text) => { if (round === commandRound && selected === zone.id) showResult(text); });
  if (round === commandRound && selected === zone.id) showResult(result.text, result.ok ? 'good' : 'critical', result.ok ? 6000 : 12_000);
}

function select(id) {
  selected = id;
  garden.select(id);
  showResult('');
  paint();
}

// ---- Hộp thoại thêm / sửa ----
// Backend chưa có API đổi tên hay xóa khu, và mỗi khu chỉ được gán ESP32 một lần.
function loadDevices() {
  const devices = garden.getDevices();
  const zone = zones.find((z) => z.id === editing);
  const select = $('zone-device');
  const current = select.value;
  const used = (id) => zones.find((z) => z.deviceId === id);
  setText('zone-device-note', zone?.deviceId ? 'Khu đã có ESP32, backend chưa cho đổi thiết bị.'
    : devices.length ? 'Có thể bỏ trống và gán ESP32 sau.' : 'Chưa có ESP32 nào. Bấm "Thêm ESP32" để thêm thiết bị trước, hoặc tạo khu rồi gán sau.');
  select.replaceChildren(h('option', { value: '', textContent: devices.length ? 'Chưa gán thiết bị' : 'Không có thiết bị' }),
    ...devices.map((d) => h('option', {
      value: d.id,
      disabled: !!used(d.id) && used(d.id).id !== editing,
      textContent: `${d.name} (${d.id})${used(d.id) ? ` · đang dùng cho ${used(d.id).name}` : ''}`,
    })));
  select.value = [...select.options].some((o) => o.value === current && !o.disabled) ? current : (zone?.deviceId ?? '');
  select.disabled = !!zone?.deviceId;
}

function openDialog(id) {
  editing = id;
  const zone = zones.find((z) => z.id === id);
  setText('zone-dialog-title', zone ? 'Sửa khu' : 'Thêm khu');
  $('zone-name').value = zone?.name ?? `Khu ${zones.length + 1}`;
  $('zone-name').disabled = !!zone;
  $('zone-plant').value = zone?.plant ?? '';
  setText('zone-error', '');
  $('zone-dialog').showModal();
  loadDevices();
}

async function submit(event) {
  event.preventDefault();
  const zone = zones.find((z) => z.id === editing);
  const form = { name: $('zone-name').value, plant: $('zone-plant').value, deviceId: $('zone-device').value };
  const error = validateZone(form);
  setText('zone-error', error);
  if (error) return;
  $('zone-save').disabled = true;
  setText('zone-error', 'Đang lưu…');
  let result = { error: '', warning: '' };
  if (zone) {
    garden.setPlant(zone.id, form.plant);
    if (!zone.deviceId && form.deviceId) result.error = await garden.assignZoneDevice(zone.id, form.deviceId);
  } else {
    result = await garden.addZone({ ...form, name: form.name.trim() });
  }
  $('zone-save').disabled = false;
  const problem = result.error || result.warning;
  setText('zone-error', problem);
  if (result.error) return;
  if (result.id) selected = result.id;
  if (!problem) $('zone-dialog').close();
  garden.select(selected);
  update();
}

// Gọi khi mở trang Khu vườn: nhận khu được chọn từ Tổng quan rồi làm mới số đo.
export function showZones() {
  const wanted = garden.selected();
  if (wanted && zones.some((z) => z.id === wanted)) selected = wanted;
  update();
  garden.refreshGarden();
}

export function initZones() {
  zones = garden.getZones();
  selected = garden.selected();
  garden.subscribe(update);
  $('zp-on').addEventListener('click', () => command('on'));
  $('zp-off').addEventListener('click', () => command('off'));
  $('zp-auto').addEventListener('click', () => command('auto'));
  // Đếm ngược chạy mỗi giây khi đang xem trang này.
  setInterval(() => { if (!$('page-khu-vuon').hidden) paint(); }, 1000);
  $('zone-plant').replaceChildren(h('option', { value: '', textContent: 'Chọn loại cây…' }),
    ...Object.entries(PLANTS).map(([key, p]) => h('option', { value: key, textContent: p.name })));
  $('zone-form').addEventListener('submit', submit);
  $('zone-cancel').addEventListener('click', () => $('zone-dialog').close());
  $('zone-reload').addEventListener('click', () => { $('zone-dialog').close(); location.hash = '#thiet-bi'; });
  $('zd-edit').addEventListener('click', () => openDialog(selected));
  $('rotate').addEventListener('input', () => $('scene').style.setProperty('--rz', `${$('rotate').value}deg`));
  buildScene();
}
