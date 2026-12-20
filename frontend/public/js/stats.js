// Thống kê cảm biến và lịch sử tưới.
import * as api from './api.js';
import { $, setText, h, table } from './dom.js';
import { drawChart } from './chart.js';
import * as garden from './garden.js';
import { bindPicker } from './picker.js';
import {
  TIME_ZONE, SOURCE_NAMES, STATUS_NAMES, STOP_NAMES, errorText, format, formatDuration, formatTime, gardenDate, toSegments,
} from './logic.js';

const METRICS = [
  { key: 'soil', name: 'Độ ẩm đất', unit: '%', color: '#8a5330' },
  { key: 'temperature', name: 'Nhiệt độ', unit: '°C', color: '#c63f21' },
  { key: 'airHumidity', name: 'Độ ẩm không khí', unit: '%', color: '#08776b' },
  { key: 'light', name: 'Ánh sáng', unit: 'lux', color: '#a86f00' },
];
const dayLabel = (date) => date.slice(5).split('-').reverse().join('/');
const hourLabel = new Intl.DateTimeFormat('vi-VN', { timeZone: TIME_ZONE, day: '2-digit', month: '2-digit', hour: '2-digit' });
let data = { sensors: null, watering: null };
let requestId = 0;
let shownZone = null;

function bucketLabel(time, granularity) {
  return granularity === 'DAY' ? dayLabel(gardenDate(time)) : hourLabel.format(time);
}

function drawAll() {
  if ($('page-thong-ke').hidden) return;
  const { sensors, watering } = data;
  for (const m of METRICS) {
    const segments = sensors ? toSegments(sensors.series, m.key, sensors.granularity)
      .map((s) => s.map((p) => ({ ...p, label: bucketLabel(p.time, sensors.granularity) }))) : [];
    drawChart($(`chart-${m.key}`), segments, m);
  }
  const days = watering?.byDay.map((d, i) => ({
    time: i,
    value: d.totalSeconds / 60,
    label: dayLabel(d.date),
    detail: `${dayLabel(d.date)}: ${d.count} lượt`,
  })) ?? [];
  drawChart($('chart-watering'), [days], { unit: 'phút', color: '#0a8fe8', bars: true });
}

function renderSensors(sensors) {
  setText('sample-note', sensors
    ? `${format(sensors.sampleCount, 0)} mẫu, gom theo ${sensors.granularity === 'DAY' ? 'ngày' : 'giờ'}.`
    : '');
  $('summary').replaceChildren(...(sensors ? METRICS.map((m) => {
    const s = sensors.summary[m.key];
    return h('div', {}, m.name,
      h('strong', {}, `${format(s?.avg)} ${m.unit}`),
      `Thấp nhất ${format(s?.min)}, cao nhất ${format(s?.max)}`);
  }) : []));
  table($('series-table'), ['Thời gian', 'Đất (%)', 'Nhiệt độ (°C)', 'Không khí (%)', 'Ánh sáng (lux)', 'Số mẫu'],
    (sensors?.series ?? []).map((p) => [
      bucketLabel(Date.parse(p.time), sensors.granularity),
      format(p.soil), format(p.temperature), format(p.airHumidity), format(p.light, 0), p.samples,
    ]), 'Chưa có số liệu.');
}

function renderRuns(response) {
  table($('runs-table'), ['Bắt đầu', 'Nguồn', 'Trạng thái', 'Thời lượng', 'Lý do dừng', 'Ghi chú'],
    (response.ok ? response.body : []).map((r) => [
      formatTime(r.startedAt),
      SOURCE_NAMES[r.source] ?? r.source,
      STATUS_NAMES[r.status] ?? r.status,
      `${r.estimated ? '≈ ' : ''}${formatDuration(r.durationSeconds)}`,
      r.stopReason ? STOP_NAMES[r.stopReason] ?? r.stopReason : '–',
      r.message ?? '',
    ]), response.ok ? 'Không có lượt tưới nào trong khoảng này.' : errorText(response));
}

export async function refreshStats() {
  const zone = garden.pickZone(true);
  if (!zone) {
    shownZone = null;
    data = { sensors: null, watering: null };
    setText('stats-message', garden.isLoaded() ? 'Chưa có khu nào gán ESP32. Vào Khu vườn để gán thiết bị.' : 'Đang tải…');
    $('stats-message').dataset.level = '';
    renderSensors(null);
    renderRuns({ ok: true, body: [] });
    setText('water-total', '');
    drawAll();
    return;
  }
  shownZone = zone.id;
  const from = $('from').value;
  const to = $('to').value;
  const id = ++requestId;
  setText('stats-message', 'Đang tải…');
  $('stats-message').dataset.level = '';
  const [sensors, watering, runs] = await Promise.all([
    api.getSensorStats(zone.deviceId, from, to), api.getWateringStats(zone.deviceId, from, to), api.getWateringRuns(zone.deviceId, from, to, $('attempts').checked),
  ]);
  if (id !== requestId) return;
  const failed = [sensors, watering].find((r) => !r.ok);
  setText('stats-message', failed ? errorText(failed) : '');
  if (failed) $('stats-message').dataset.level = 'critical';
  data = { sensors: sensors.ok ? sensors.body : null, watering: watering.ok ? watering.body : null };
  renderSensors(data.sensors);
  const w = data.watering;
  setText('water-total', w ? [
    `${w.totalCount} lượt, tổng ${formatDuration(w.totalSeconds)}.`,
    ...w.bySource.map((s) => `${SOURCE_NAMES[s.source] ?? s.source}: ${s.count} lượt.`),
  ].join(' ') : '');
  renderRuns(runs);
  drawAll();
}

function preset(days) {
  $('from').value = gardenDate(Date.now(), days - 1);
  $('to').value = gardenDate();
}

export function initStats() {
  preset(7);
  const render = bindPicker('pick-stats', refreshStats);
  garden.subscribe(() => { if (!$('page-thong-ke').hidden && garden.pickZone(true)?.id !== shownZone) refreshStats(); });
  render();
  $('range-form').addEventListener('submit', (event) => { event.preventDefault(); refreshStats(); });
  for (const button of $('range-form').querySelectorAll('[data-days]')) {
    button.addEventListener('click', () => { preset(Number(button.dataset.days)); refreshStats(); });
  }
  $('attempts').addEventListener('change', refreshStats);
  let timer;
  let width = innerWidth;
  addEventListener('resize', () => {
    if (innerWidth === width) return;
    width = innerWidth;
    clearTimeout(timer);
    timer = setTimeout(drawAll, 150);
  });
}
