import test from 'node:test';
import assert from 'node:assert/strict';
import {
  normalizeReading, soilState, tankState, pumpControls, pumpChangeMessage, errorText,
  buildAlerts, toSegments, formatDuration, gardenDate, unseenNotifications, notificationKey, pushState,
  PLANTS, plantAdvice, soilColor, normalizeDevices, sanitizeZones, validateZone, zoneState, summarizeGarden, buildZoneAlerts, zonePumpControls, pumpRemaining, normalizePump, ackText, ACK_TEXT, validateAccount, validateDevice, sanitizeDevices,
} from '../public/js/logic.js';

const pump = (extra = {}) => ({ deviceReachable: true, pumpRunning: false, waterAvailable: true, mode: 'automatic', activeRun: null, ...extra });

test('đọc số đo, trường thiếu thành null', () => {
  const r = normalizeReading({ recordedAt: '2026-11-28T05:00:00.123456Z', soil: 41.5, waterStatus: 0 });
  assert.equal(r.soil, 41.5);
  assert.equal(r.waterStatus, 0);
  assert.equal(r.light, null);
  assert.equal(normalizeReading({}), null);
});

test('ngưỡng đất', () => {
  assert.deepEqual([29.9, 30, 45, null].map((v) => soilState(v).key), ['dry', 'ok', 'wet', 'unknown']);
});

test('bình nước ưu tiên API bơm, thiếu thì dùng số đo đã lưu', () => {
  assert.equal(tankState(pump(), { waterStatus: 0 }).key, 'available');
  assert.equal(tankState(null, { waterStatus: 0 }).key, 'empty');
  assert.match(tankState(pump({ deviceReachable: false, waterAvailable: null }), { waterStatus: 1 }).note, /đã lưu/);
  assert.equal(tankState(null, null).key, 'unknown');
});

test('nút bơm theo điều kiện của backend', () => {
  assert.deepEqual(pumpControls(pump()), { on: true, off: true, auto: false });
  assert.equal(pumpControls(pump({ activeRun: {}, pumpRunning: true, mode: 'manual_on' })).auto, false);
  assert.equal(pumpControls(pump({ waterAvailable: false })).on, false);
  assert.equal(pumpControls(pump({ mode: 'manual_off' })).auto, true);
  assert.deepEqual(pumpControls(pump({ deviceReachable: false })), { on: false, off: true, auto: false });
});

test('thông báo khi bơm tự dừng', () => {
  assert.equal(pumpChangeMessage(pump(), pump()), null);
  assert.equal(pumpChangeMessage(pump({ pumpRunning: true }), pump()), 'Bơm đã dừng.');
  assert.match(pumpChangeMessage(pump({ pumpRunning: true }), pump({ waterAvailable: false })), /hết nước/);
});

test('hiển thị lỗi của backend', () => {
  assert.equal(errorText({ status: 409, body: { code: 'WATER_EMPTY', detail: 'Đã hết nước.' } }), 'Đã hết nước.');
  assert.match(errorText({ status: 400, body: { detail: 'Invalid request content.' } }), /chưa hợp lệ/);
  assert.match(errorText({ status: 0, body: null }), /máy chủ web/);
});

test('cảnh báo', () => {
  const alerts = buildAlerts({ latest: { time: 0, soil: 20, waterStatus: 0 }, pump: pump({ mode: 'manual_off', waterAvailable: false }), backendError: false, now: 600_000 });
  assert.equal(alerts.length, 3);
});

test('biểu đồ để trống khung thiếu số liệu', () => {
  const series = ['00', '01', '05'].map((h) => ({ time: `2026-11-28T${h}:00:00Z`, soil: 40 }));
  assert.equal(toSegments(series, 'soil', 'HOUR').length, 2);
});

test('thời lượng và ngày theo giờ Việt Nam', () => {
  assert.equal(formatDuration(900), '15 phút');
  assert.equal(formatDuration(75), '1 phút 15 giây');
  assert.equal(gardenDate(Date.parse('2026-11-27T18:00:00Z')), '2026-11-28');
});

test('chỉ đẩy thông báo chưa đọc và chưa từng đẩy, cũ trước mới sau', () => {
  const list = [
    { id: 3, createdAt: 'c', read: false },
    { id: 2, createdAt: 'b', read: true },
    { id: 1, createdAt: 'a', read: false },
  ];
  assert.deepEqual(unseenNotifications(list, []).map((n) => n.id), [1, 3]);
  assert.deepEqual(unseenNotifications(list, [notificationKey(list[2])]).map((n) => n.id), [3]);
});

test('trạng thái thông báo trên máy theo quyền của trình duyệt', () => {
  assert.equal(pushState(false, false, true).on, false);
  assert.equal(pushState(true, 'denied', true).button, '');
  assert.equal(pushState(true, 'default', false).button, 'Bật thông báo');
  assert.equal(pushState(true, 'granted', false).on, false);
  assert.equal(pushState(true, 'granted', true).on, true);
});

test('thiết bị: nhận danh sách chuỗi hoặc đối tượng, bỏ ID sai và trùng', () => {
  const list = normalizeDevices([
    'ESP32-AAA', { deviceId: 'ESP32-BBB', displayName: ' Chậu ', online: false },
    { deviceId: 'ESP32-BBB' }, { deviceId: '../x' }, 5, null,
  ]);
  assert.deepEqual(list.map((d) => [d.id, d.name, d.online]), [['ESP32-AAA', 'ESP32-AAA', null], ['ESP32-BBB', 'Chậu', false]]);
  assert.deepEqual(normalizeDevices({ not: 'array' }), []);
});

test('khu vườn: kiểm tra dữ liệu nhập và dữ liệu lưu trong trình duyệt', () => {
  assert.match(validateZone({ name: ' ', plant: 'ot', deviceId: 'ESP32-A' }), /tên/);
  assert.match(validateZone({ name: 'A', plant: 'khong', deviceId: 'ESP32-A' }), /cây/);
  assert.match(validateZone({ name: 'A', plant: 'ot', deviceId: '' }), /ESP32/);
  assert.equal(validateZone({ name: 'A', plant: 'ot', deviceId: 'ESP32-A' }), '');
  const good = { id: 'z1', name: 'A', plant: 'ot', deviceId: 'ESP32-A' };
  assert.deepEqual(sanitizeZones([good, good, { ...good, id: 'z2', plant: 'x' }, null, 'rác']), [good]);
  assert.deepEqual(sanitizeZones('rác'), []);
  assert.equal(sanitizeZones(Array.from({ length: 20 }, (_, i) => ({ ...good, id: `z${i}` }))).length, 9);
});

test('khu vườn: gợi ý theo loại cây và màu đất', () => {
  assert.equal(plantAdvice('ot', null).key, 'unknown');
  assert.equal(plantAdvice('ot', PLANTS.ot.soilMin - 1).key, 'dry');
  assert.equal(plantAdvice('ot', PLANTS.ot.soilMax + 1).key, 'wet');
  assert.equal(plantAdvice('ot', 40).key, 'good');
  assert.notEqual(soilColor(10), soilColor(70));
});

test('tài khoản và thiết bị: kiểm tra dữ liệu nhập', () => {
  assert.match(validateAccount({ username: 'ab', password: '123456' }, 'login'), /Tên đăng nhập/);
  assert.match(validateAccount({ username: 'uyen', password: '123' }, 'login'), /Mật khẩu/);
  assert.match(validateAccount({ username: 'uyen', password: '123456', confirm: 'x' }, 'register'), /giống/);
  assert.equal(validateAccount({ username: 'uyen.dang', password: '123456', confirm: '123456' }, 'register'), '');
  const have = [{ id: 'ESP32-AAA', name: 'A' }];
  assert.match(validateDevice({ id: 'ESP32 AAA', name: 'x' }, have), /Mã thiết bị/);
  assert.match(validateDevice({ id: 'ESP32-AAA', name: 'x' }, have), /đã được thêm/);
  assert.match(validateDevice({ id: 'ESP32-BBB', name: ' ' }, have), /tên/);
  assert.equal(validateDevice({ id: 'ESP32-AAA', name: 'x' }, have, 'ESP32-AAA'), '');
  assert.deepEqual(sanitizeDevices([{ id: 'ESP32-A', name: 'a' }, { id: 'ESP32-A', name: 'b' }, { id: 'esp32-a', name: 'c' }, { id: '../', name: 'd' }, 7]), [{ id: 'ESP32-A', name: 'a' }, { id: 'esp32-a', name: 'c' }]);
  assert.match(validateDevice({ id: 'a'.repeat(33), name: 'x' }), /1–32/);
  assert.equal(validateDevice({ id: 'Vuon-01', name: 'x' }, [{ id: 'vuon-01', name: 'a' }]), '');
});

const NOW = Date.parse('2026-12-12T10:00:00Z');
const reading = (over = {}) => ({ time: NOW - 5000, soil: 40, temperature: 25, airHumidity: 70, light: 1000, pumpStatus: 0, waterStatus: 1, ...over });
const zone = (id, deviceId, plant = 'ot') => ({ id, name: `Khu ${id}`, plant, deviceId });

test('tổng quan: đếm khu theo tình trạng, mỗi khu theo thiết bị của nó', () => {
  const zones = [zone('1', 'A'), zone('2', 'B'), zone('3', 'C'), zone('4', 'D')];
  const entries = new Map([
    ['A', { reading: reading({ soil: 10 }) }],
    ['B', { reading: reading({ pumpStatus: 1 }), pump: normalizePump({ online: true, pump: true, water: true, mode: 'manual_on', remainingSeconds: 60 }, NOW) }],
    ['C', { reading: reading({ time: NOW - 10 * 60_000, waterStatus: 0 }) }],
  ]);
  assert.deepEqual(summarizeGarden(zones, entries, NOW), { total: 4, dry: 1, wet: 0, good: 1, offline: 1, noData: 1, noWater: 0, pumping: 1 });
  assert.equal(zoneState(zones[0], entries.get('A'), NOW).running, false);
  assert.equal(zoneState(zones[1], entries.get('B'), NOW).running, true);
});

test('tổng quan: cảnh báo hết nước, mất kết nối đứng trước cảnh báo đất khô', () => {
  const zones = [zone('1', 'A'), zone('2', 'B')];
  const entries = new Map([
    ['A', { reading: reading({ soil: 10 }) }],
    ['B', { reading: reading({ waterStatus: 0 }) }],
  ]);
  const alerts = buildZoneAlerts(zones, entries, NOW);
  assert.deepEqual(alerts.map((a) => a.level), ['critical', 'warning']);
  assert.match(alerts[0].text, /Khu 2: bình hết nước/);
  assert.match(alerts[1].text, /Khu 1: Đất hơi khô/);
  const offline = buildZoneAlerts([zone('1', 'A')], new Map([['A', { reading: reading({ time: NOW - 600_000 }) }]]), NOW);
  assert.match(offline[0].text, /mất kết nối/);
});

test('bơm theo khu: nút bấm được theo trạng thái, trạng thái Will offline chặn lệnh', () => {
  const z = zone('1', 'A');
  const state = (entry) => zoneState(z, entry, NOW);
  const idle = state({ reading: reading(), pump: normalizePump({ online: true, pump: false, water: true, mode: 'automatic' }, NOW) });
  assert.deepEqual(zonePumpControls(idle), { on: true, off: true, auto: false });
  assert.deepEqual(zonePumpControls(idle, true), { on: false, off: false, auto: false });
  const running = state({ reading: reading(), pump: normalizePump({ online: true, pump: true, water: true, mode: 'manual_on', remainingSeconds: 100 }, NOW) });
  assert.deepEqual(zonePumpControls(running), { on: false, off: true, auto: true });
  assert.equal(Math.round(pumpRemaining(running, NOW + 10_000)), 90);
  const empty = state({ reading: reading(), pump: normalizePump({ online: true, pump: false, water: false, mode: 'automatic' }, NOW) });
  assert.equal(zonePumpControls(empty).on, false);
  const willOffline = state({ reading: reading(), pump: normalizePump({ online: false }, NOW) });
  assert.deepEqual(zonePumpControls(willOffline), { on: false, off: false, auto: false });
  assert.equal(willOffline.running, false);
});

test('mã kết quả của ESP32 có lời giải thích tiếng Việt', () => {
  assert.match(ackText('WATER_EMPTY'), /hết/);
  assert.match(ackText('LA_LUNG'), /LA_LUNG/);
  assert.equal(normalizePump(null), null);
  assert.equal(normalizePump({ remainingSeconds: -5 }).remaining, 0);
});
