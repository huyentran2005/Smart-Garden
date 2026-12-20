// Trang Tổng quan: tình hình cả vườn, gom từ tất cả các khu.
import { $, setText, h } from './dom.js';
import * as garden from './garden.js';
import {
  PLANTS, buildZoneAlerts, format, formatDuration, describeNext, pumpRemaining, relativeTime, summarizeGarden, zoneState,
} from './logic.js';

const TILES = [
  ['dry', 'Cần tưới'], ['pumping', 'Đang bơm'], ['noWater', 'Hết nước'], ['offline', 'Mất kết nối'],
];
const BADGE = { dry: 'warning', wet: 'warning', good: 'good', offline: 'critical', unknown: 'unknown', nodevice: 'unknown' };

function card(zone) {
  const s = zoneState(zone, garden.entry(zone.deviceId));
  const r = s.reading;
  const pump = s.online && s.running ? `Đang bơm${pumpRemaining(s) === null ? '' : `, còn ${formatDuration(pumpRemaining(s))}`}` : s.online ? 'Bơm đang tắt' : '';
  const water = s.water === false ? ' · Hết nước' : '';
  const link = h('a', { href: '#khu-vuon', className: 'zone-card', onclick: () => garden.select(zone.id) },
    h('span', { className: 'zc-name' }, zone.name),
    h('span', { className: 'zc-plant' }, PLANTS[zone.plant]?.name ?? 'Chưa chọn cây'),
    h('span', { className: 'zc-soil' }, h('b', {}, s.online ? format(r.soil, 0) : '–'), '%'),
    h('span', { className: 'badge', 'data-level': BADGE[s.key] }, s.key === 'offline' ? 'Mất kết nối' : s.key === 'nodevice' ? 'Chưa gán ESP32' : s.key === 'unknown' ? 'Chưa có số đo' : s.advice.text),
    h('span', { className: 'zc-line' }, s.online ? `${format(r.temperature)} °C · ${format(r.airHumidity, 0)}% · ${format(r.light, 0)} lux` : ''),
    h('span', { className: 'zc-line' }, `${pump}${water}`));
  link.dataset.running = String(s.running);
  return link;
}

let signature = '';
function render() {
  const zones = garden.getZones();
  const entries = garden.allEntries();
  const now = Date.now();
  const sum = summarizeGarden(zones, entries, now);

  const newest = Math.max(0, ...zones.map((z) => garden.entry(z.deviceId)?.reading?.time ?? 0));
  const allDown = zones.length > 0 && sum.offline + sum.noData + sum.noDevice === zones.length;
  document.body.classList.toggle('stale', allDown);
  setText('connection', garden.lastError() ? garden.lastError() : !garden.isLoaded() ? 'Đang tải…' : !zones.length ? 'Chưa có khu nào' : !newest ? 'Đang chờ số đo đầu tiên' : `Cập nhật ${relativeTime(newest, now)}`);

  $('ov-empty').hidden = zones.length > 0;
  $('ov-tiles').hidden = !zones.length;
  setText('ov-total', `${sum.total} khu · ${sum.good} đủ ẩm`);
  for (const [key] of TILES) {
    setText(`ov-${key}`, String(sum[key]));
    $(`ov-${key}`).closest('div').dataset.active = String(sum[key] > 0);
  }

  // Lượt tưới gần nhất trong tất cả các khu (backend trả sẵn trong /api/gardens).
  const upcoming = zones.filter((z) => z.snapshot?.next).sort((a, b) => Date.parse(a.snapshot.next.startsAt) - Date.parse(b.snapshot.next.startsAt))[0];
  setText('next-home', upcoming ? `${upcoming.name}: ${describeNext(upcoming.snapshot.next)}` : garden.isLoaded() ? 'Chưa có lượt tưới nào được lên lịch.' : 'Đang tải');

  const alerts = buildZoneAlerts(zones, entries, now);
  const list = $('alerts');
  const next = alerts.map((a) => `${a.level}:${a.text.replace(/\d+ (giây|phút|giờ|ngày) trước/, '')}`).join('|');
  if (next !== signature) {
    signature = next;
    list.replaceChildren(...alerts.map((a) => h('li', { 'data-level': a.level }, a.text)));
  }

  // Dựng lại thẻ mỗi lần làm mới: thẻ ít, nội dung nhỏ.
  $('ov-zones').replaceChildren(...zones.map(card));
}

export function initOverview() {
  garden.subscribe(render);
  setInterval(render, 1000);
  render();
}
