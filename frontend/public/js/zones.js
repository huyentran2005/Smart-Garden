// Khu vườn 3D: mỗi khu là một luống gắn với một ESP32 và một loại cây.
import * as garden from './garden.js';
import { getDevices as storedDevices, getZones, saveZones } from './accounts.js';
import { $, setText, h } from './dom.js';
import {
  PLANTS, MAX_ZONES, DEVICE_STOP_NAMES, PUMP_MODE_NAMES, format, formatDuration, pumpRemaining, relativeTime,
  sanitizeZones, soilColor, soilState, validateZone, zonePumpControls, zoneState,
} from './logic.js';

const SVG = 'http://www.w3.org/2000/svg';
let zones = [];
let selected = null;
let devices = [];
let editing = null; // id khu đang sửa, null là thêm mới
let armedDelete = false;
let refs = new Map();

const load = getZones;
const save = () => saveZones(zones);

// ---- Hình cây (SVG đơn giản, mỗi loại một dáng) ----
const stem = ['path', { d: 'M20 48 V20', stroke: '#3f7d34', 'stroke-width': 3, fill: 'none', 'stroke-linecap': 'round' }];
const leaf = (cx, cy, rx, ry, rot, fill = '#4caf50') => ['ellipse', { cx, cy, rx, ry, fill, transform: `rotate(${rot} ${cx} ${cy})` }];
const SHAPES = {
  'rau-muong': [stem, leaf(12, 24, 4, 11, -30), leaf(28, 22, 4, 11, 30), leaf(20, 12, 4, 10, 0, '#5dbb63'), leaf(14, 38, 3.5, 8, -40), leaf(26, 38, 3.5, 8, 40)],
  'xa-lach': [leaf(10, 36, 7, 11, -35, '#7ccf6b'), leaf(30, 36, 7, 11, 35, '#7ccf6b'), leaf(20, 30, 8, 13, 0, '#95db7e'), leaf(14, 40, 6, 8, -15, '#5dbb63'), leaf(26, 40, 6, 8, 15, '#5dbb63')],
  'ca-chua': [stem, leaf(10, 26, 7, 4, -20, '#3f9b45'), leaf(30, 18, 7, 4, 20, '#3f9b45'), ['circle', { cx: 12, cy: 36, r: 5, fill: '#e53935' }], ['circle', { cx: 28, cy: 32, r: 5, fill: '#e53935' }], ['circle', { cx: 21, cy: 14, r: 4, fill: '#ef6c5b' }]],
  'ot': [stem, leaf(11, 22, 7, 4, -25, '#3f9b45'), leaf(29, 16, 7, 4, 25, '#3f9b45'), leaf(11, 36, 3, 8, 15, '#d32f2f'), leaf(29, 32, 3, 8, -15, '#f4511e')],
  'hoa-hong': [stem, leaf(11, 34, 7, 4, -25, '#3f9b45'), leaf(29, 30, 7, 4, 25, '#3f9b45'), ['circle', { cx: 20, cy: 14, r: 9, fill: '#e91e63' }], ['circle', { cx: 20, cy: 14, r: 5.5, fill: '#f06292' }], ['circle', { cx: 20, cy: 14, r: 2.2, fill: '#ad1457' }]],
};

function plantSvg(key) {
  const svg = document.createElementNS(SVG, 'svg');
  svg.setAttribute('viewBox', '0 0 40 50');
  svg.setAttribute('aria-hidden', 'true');
  for (const [tag, attrs] of SHAPES[key]) {
    const node = document.createElementNS(SVG, tag);
    for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, v);
    svg.append(node);
  }
  return svg;
}

// ---- Cảnh 3D ----
const SPOTS = [[22, 24], [66, 22], [26, 66], [68, 68]];

function bed(zone) {
  const soil = h('div', { className: 'soil-top' });
  const plants = SPOTS.map(([x, y]) => h('div', { className: 'plant' }, plantSvg(zone.plant)));
  plants.forEach((p, i) => p.style.cssText = `left:${SPOTS[i][0]}%;top:${SPOTS[i][1]}%`);
  const label = h('div', { className: 'tag' });
  const rain = h('div', { className: 'rain' }, ...[0, 1, 2, 3, 4].map((i) => h('span', { style: `--i:${i}` })));
  const button = h('button', {
    type: 'button', className: 'bed', onclick: () => select(zone.id),
  }, soil, ...['n', 'e', 's', 'w'].map((d) => h('i', { className: `side side-${d}` })), ...plants, rain, h('div', { className: 'tag-wrap' }, label));
  refs.set(zone.id, { button, soil, plants, label, rain });
  return button;
}

function addTile() {
  const full = zones.length >= MAX_ZONES;
  return h('button', {
    type: 'button', className: 'bed add', disabled: full, title: full ? `Tối đa ${MAX_ZONES} khu` : 'Thêm khu',
    'aria-label': full ? `Đã đủ ${MAX_ZONES} khu` : 'Thêm khu mới', onclick: () => openDialog(null),
  }, h('div', { className: 'soil-top' }), h('div', { className: 'tag-wrap' }, h('div', { className: 'plus' }, '+')));
}

function buildScene() {
  refs = new Map();
  $('board').replaceChildren(...zones.map(bed), addTile());
  const rows = Math.ceil((zones.length + 1) / 3);
  $('board').style.setProperty('--rows', String(rows));
  $('board').style.setProperty('--cols', String(Math.min(3, zones.length + 1)));
  setText('zone-empty', zones.length ? '' : 'Chưa có khu nào. Bấm + để thêm khu đầu tiên.');
  paint();
}

function status(zone) {
  const entry = garden.entry(zone.deviceId);
  return { entry, ...zoneState(zone, entry) };
}

function paint() {
  for (const zone of zones) {
    const r = refs.get(zone.id);
    if (!r) continue;
    const { reading, online, advice } = status(zone);
    r.button.dataset.state = !reading ? 'unknown' : online ? advice.key : 'offline';
    r.button.dataset.selected = String(zone.id === selected);
    r.button.setAttribute('aria-pressed', String(zone.id === selected));
    r.button.setAttribute('aria-label', `${zone.name}, ${PLANTS[zone.plant].name}, ${reading ? `đất ${format(reading.soil, 0)}%` : 'chưa có số đo'}`);
    r.soil.style.background = soilColor(online ? reading?.soil : null);
    r.rain.hidden = !zoneState(zone, garden.entry(zone.deviceId)).running;
    r.label.textContent = `${zone.name} · ${reading && online ? `${format(reading.soil, 0)}%` : reading ? 'mất kết nối' : '–'}`;
  }
  paintDetail();
}

// ---- Bảng chi tiết khu đang chọn ----
function paintDetail() {
  const zone = zones.find((z) => z.id === selected);
  $('zone-detail').hidden = !zone;
  if (!zone) return;
  const { entry, reading, online, advice, running, water } = status(zone);
  devices = storedDevices();
  const device = devices.find((d) => d.id === zone.deviceId);
  setText('zd-title', zone.name);
  setText('zd-sub', `${PLANTS[zone.plant].name} · ${device?.name && device.name !== zone.deviceId ? `${device.name} · ` : ''}${zone.deviceId}`);
  setText('zd-soil', reading ? format(reading.soil) : '–');
  setText('zd-temp', reading ? format(reading.temperature) : '–');
  setText('zd-air', reading ? format(reading.airHumidity) : '–');
  setText('zd-light', reading ? format(reading.light, 0) : '–');
  setText('zd-pump', !reading || !online ? '–' : running ? 'Đang bơm' : 'Đang tắt');
  setText('zd-water', !reading || !online ? '–' : water === false ? 'Hết nước' : water ? 'Còn nước' : 'Không rõ');
  const state = !reading ? { text: entry?.message ?? 'Đang tải số đo…' }
    : !online ? { text: `Thiết bị không gửi dữ liệu mới. Số đo cuối ${relativeTime(reading.time, Date.now())}.` }
      : { text: `${soilState(reading.soil).text}. ${advice.text}.` };
  setText('zd-advice', state.text);
  $('zd-advice').dataset.level = !reading || !online || advice.key !== 'good' ? 'warning' : 'good';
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
  const busy = garden.isBusy(zone.deviceId);
  const left = pumpRemaining(state);
  setText('zp-state', !state.online ? 'Không điều khiển được vì thiết bị mất kết nối.'
    : state.running ? `Đang bơm${left === null ? '' : `, còn ${formatDuration(left)}`}` : 'Bơm đang tắt');
  const mode = PUMP_MODE_NAMES[state.pump?.mode];
  const stop = !state.running && state.online ? DEVICE_STOP_NAMES[state.pump?.stopReason] : null;
  setText('zp-mode', state.online ? [mode && `Chế độ: ${mode}`, stop && `Lần trước: ${stop}`, state.water === false && 'Bình hết nước'].filter(Boolean).join(' · ') : '');
  const can = zonePumpControls(state, busy);
  $('zp-on').disabled = !can.on;
  $('zp-off').disabled = !can.off;
  $('zp-auto').disabled = !can.auto;
  $('zp-duration').disabled = !can.on;
}

async function command(action) {
  const zone = zones.find((z) => z.id === selected);
  if (!zone) return;
  const seconds = action === 'on' ? Number($('zp-duration').value) || null : null;
  const result = await garden.sendPump(zone.deviceId, action, seconds, (text) => showResult(text));
  if (selected === zone.id) showResult(result.text, result.ok ? 'good' : 'critical', result.ok ? 6000 : 12_000);
}

function select(id) {
  selected = id;
  garden.select(id);
  showResult('');
  armedDelete = false;
  setText('zd-delete', 'Xóa khu');
  paint();
}

// ---- Hộp thoại thêm / sửa ----
function loadDevices() {
  devices = storedDevices().map((d) => ({ ...d, online: null }));
  const select = $('zone-device');
  const current = select.value;
  setText('zone-device-note', devices.length ? '' : 'Chưa có ESP32 nào. Bấm "Thêm ESP32" để thêm thiết bị trước.');
  const used = (id) => zones.find((z) => z.deviceId === id && z.id !== editing);
  select.replaceChildren(h('option', { value: '', textContent: devices.length ? 'Chọn thiết bị…' : 'Không có thiết bị' }),
    ...devices.map((d) => h('option', {
      value: d.id,
      textContent: `${d.name} (${d.id})${used(d.id) ? ` · đang dùng cho ${used(d.id).name}` : ''}`,
    })));
  const saved = zones.find((z) => z.id === editing)?.deviceId;
  select.value = [...select.options].some((o) => o.value === current) ? current : (saved ?? '');
}

function openDialog(id) {
  editing = id;
  const zone = zones.find((z) => z.id === id);
  setText('zone-dialog-title', zone ? 'Sửa khu' : 'Thêm khu');
  $('zone-name').value = zone?.name ?? `Khu ${zones.length + 1}`;
  $('zone-plant').value = zone?.plant ?? '';
  setText('zone-error', '');
  $('zone-dialog').showModal();
  loadDevices();
}

async function submit(event) {
  event.preventDefault();
  const form = { name: $('zone-name').value, plant: $('zone-plant').value, deviceId: $('zone-device').value };
  const error = validateZone(form);
  setText('zone-error', error);
  if (error) return;
  const clean = { ...form, name: form.name.trim().slice(0, 40) };
  if (editing) zones = zones.map((z) => (z.id === editing ? { ...z, ...clean } : z));
  else {
    const zone = { id: `z${Date.now().toString(36)}${Math.random().toString(36).slice(2, 5)}`, ...clean };
    zones = [...zones, zone];
    selected = zone.id;
    garden.select(zone.id);
  }
  save();
  $('zone-dialog').close();
  buildScene();
  garden.refreshGarden();
}

function removeSelected() {
  if (!armedDelete) {
    armedDelete = true;
    setText('zd-delete', 'Bấm lần nữa để xóa');
    return;
  }
  zones = zones.filter((z) => z.id !== selected);
  selected = null;
  armedDelete = false;
  save();
  buildScene();
}

// Gọi khi mở trang Khu vườn: nhận khu được chọn từ Tổng quan rồi làm mới số đo.
export function showZones() {
  const wanted = garden.selected();
  if (wanted && zones.some((z) => z.id === wanted)) selected = wanted;
  paint();
  garden.refreshGarden();
}

export function initZones() {
  zones = load();
  selected = zones[0]?.id ?? null;
  garden.select(selected);
  garden.subscribe(paint);
  $('zp-on').addEventListener('click', () => command('on'));
  $('zp-off').addEventListener('click', () => command('off'));
  $('zp-auto').addEventListener('click', () => command('auto'));
  // Đếm ngược chạy mỗi giây khi đang xem trang này.
  setInterval(() => { if (!$('page-khu-vuon').hidden) paintDetail(); }, 1000);
  $('zone-plant').replaceChildren(h('option', { value: '', textContent: 'Chọn loại cây…' }),
    ...Object.entries(PLANTS).map(([key, p]) => h('option', { value: key, textContent: p.name })));
  $('zone-form').addEventListener('submit', submit);
  $('zone-cancel').addEventListener('click', () => $('zone-dialog').close());
  $('zone-reload').addEventListener('click', () => { $('zone-dialog').close(); location.hash = '#thiet-bi'; });
  $('zd-edit').addEventListener('click', () => openDialog(selected));
  $('zd-delete').addEventListener('click', removeSelected);
  $('rotate').addEventListener('input', () => $('scene').style.setProperty('--rz', `${$('rotate').value}deg`));
  buildScene();
}
