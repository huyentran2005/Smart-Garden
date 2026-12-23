import test from 'node:test';
import assert from 'node:assert/strict';
import {
  normalizeReading, soilState, errorText,
  toSegments, formatDuration, gardenDate, unseenNotifications, notificationKey, pushState,
  PLANTS, plantAdvice, soilColor, normalizeDevices, normalizeGardens, validateZone, zoneState, summarizeGarden, buildZoneAlerts, zonePumpControls, pumpRemaining, normalizePump, ackText, ACK_TEXT, validateAccount, validateDevice, commandOutcome, sessionFromAuth, sessionValid, describeNext,
  DEVICE_STOP_NAMES, PUMP_MODE_NAMES, STOP_NAMES,
} from '../public/js/logic.js';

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

test('hiển thị lỗi của backend', () => {
  assert.equal(errorText({ status: 409, body: { code: 'WATER_EMPTY', detail: 'Đã hết nước.' } }), 'Đã hết nước.');
  assert.match(errorText({ status: 401, body: null }), /đăng nhập lại/);
  assert.match(errorText({ status: 409, body: { code: 'EMAIL_ALREADY_REGISTERED', detail: 'Email is already registered' } }), /đã được đăng ký/);
  assert.match(errorText({ status: 409, body: { code: 'GARDEN_ALREADY_HAS_DEVICE', detail: 'x' } }), /đã có ESP32/);
  assert.match(errorText({ status: 400, body: { detail: 'Invalid request content.' } }), /chưa hợp lệ/);
  assert.match(errorText({ status: 0, body: null }), /máy chủ web/);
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

test('khu vườn: gợi ý theo loại cây và màu đất', () => {
  assert.equal(plantAdvice('ot', null).key, 'unknown');
  assert.equal(plantAdvice('ot', PLANTS.ot.soilMin - 1).key, 'dry');
  assert.equal(plantAdvice('ot', PLANTS.ot.soilMax + 1).key, 'wet');
  assert.equal(plantAdvice('ot', 40).key, 'good');
  assert.notEqual(soilColor(10), soilColor(70));
});

test('thiết bị: đọc danh sách của backend, bỏ mã sai và trùng', () => {
  const list = normalizeDevices([
    { deviceId: 'ESP32-AAA', displayName: ' Chậu ', createdAt: '2026-12-01T00:00:00Z' },
    { deviceId: 'ESP32-AAA', displayName: 'trùng' }, { deviceId: '../x' }, { deviceId: 'ESP32-BBB' }, 5, null,
  ]);
  assert.deepEqual(list.map((d) => [d.id, d.name]), [['ESP32-AAA', 'Chậu'], ['ESP32-BBB', 'ESP32-BBB']]);
  assert.deepEqual(normalizeDevices({ not: 'array' }), []);
});

test('khu vườn: đọc /api/gardens, loại cây lấy từ bộ nhớ trình duyệt', () => {
  const body = [
    { id: 1, name: 'Ban công', deviceId: 'ESP32-A', latestReading: { recordedAt: '2026-12-12T09:59:55Z', soil: 40 }, pump: { deviceReachable: true, pumpRunning: true, waterAvailable: true, mode: 'manual_on', remainingSeconds: 30, activeRun: { source: 'MANUAL', remainingSeconds: 30 } }, nextWatering: { startsAt: '2026-12-13T00:00:00Z' } },
    { id: 2, name: 'Chưa gán', deviceId: null, latestReading: null, pump: null, nextWatering: null },
    { id: 1, name: 'Trùng' }, { id: 'x', name: 'Sai' }, null,
  ];
  const zones = normalizeGardens(body, { 1: 'ot', 2: 'khong-co' });
  assert.deepEqual(zones.map((z) => [z.id, z.plant, z.deviceId]), [['1', 'ot', 'ESP32-A'], ['2', null, null]]);
  assert.equal(zones[0].snapshot.reading.soil, 40);
  assert.equal(zones[0].snapshot.pump.running, true);
  assert.equal(zones[0].snapshot.pump.remaining, 30);
  assert.equal(zones[1].snapshot, null);
  assert.equal(normalizeGardens(Array.from({ length: 20 }, (_, i) => ({ id: i + 1, name: 'K' })), {}).length, 9);
  assert.deepEqual(normalizeGardens('rác'), []);
});

test('khu vườn: kiểm tra dữ liệu nhập', () => {
  assert.match(validateZone({ name: ' ', plant: 'ot' }), /tên/);
  assert.match(validateZone({ name: 'A', plant: 'khong' }), /cây/);
  assert.equal(validateZone({ name: 'A', plant: 'ot', deviceId: '' }), '');
  assert.equal(validateZone({ name: 'A', plant: 'ot', deviceId: 'ESP32-A' }), '');
  assert.match(validateZone({ name: 'A', plant: 'ot', deviceId: 'a b' }), /không hợp lệ/);
});

test('tài khoản: email và mật khẩu 8–72 ký tự như backend', () => {
  assert.match(validateAccount({ email: 'uyen', password: '12345678' }, 'login'), /email/);
  assert.match(validateAccount({ email: 'u@x.vn', password: '1234567' }, 'login'), /8 ký tự/);
  assert.match(validateAccount({ email: 'u@x.vn', password: 'a'.repeat(73) }, 'login'), /72/);
  assert.match(validateAccount({ email: 'u@x.vn', password: 'đ'.repeat(40) }, 'login'), /72 byte/);
  assert.match(validateAccount({ email: 'u@x.vn', password: '12345678', confirm: 'x' }, 'register'), /giống/);
  assert.equal(validateAccount({ email: 'u@x.vn', password: '12345678' }, 'login'), '');
  assert.equal(validateAccount({ email: 'u@x.vn', password: '12345678', confirm: '12345678' }, 'register'), '');
});

test('phiên đăng nhập theo AuthResponse', () => {
  const session = sessionFromAuth({ userId: 1, email: 'u@x.vn', accessToken: 'abc.def.ghi', tokenType: 'Bearer', expiresIn: 3600 }, 1000);
  assert.deepEqual(session, { token: 'abc.def.ghi', email: 'u@x.vn', expiresAt: 3_601_000 });
  assert.equal(sessionFromAuth({ email: 'u@x.vn' }), null);
  assert.equal(sessionValid(session, 1000), true);
  assert.equal(sessionValid(session, 3_580_000), false); // sắp hết hạn thì đăng nhập lại
  assert.equal(sessionValid(null), false);
});

test('thiết bị: kiểm tra dữ liệu nhập', () => {
  const have = [{ id: 'ESP32-AAA', name: 'A' }];
  assert.match(validateDevice({ id: 'ESP32 AAA', name: 'x' }, have), /Mã thiết bị/);
  assert.match(validateDevice({ id: 'ESP32-AAA', name: 'x' }, have), /đã được thêm/);
  assert.match(validateDevice({ id: 'ESP32-BBB', name: ' ' }, have), /tên/);
  assert.match(validateDevice({ id: 'a'.repeat(33), name: 'x' }), /1–32/);
  assert.equal(validateDevice({ id: 'Vuon-01', name: 'x' }, [{ id: 'vuon-01', name: 'a' }]), '');
});

test('lệnh bơm: từng trạng thái của backend', () => {
  assert.equal(commandOutcome({ state: 'PENDING' }), null);
  assert.equal(commandOutcome({ state: 'PUBLISHED' }), null);
  assert.equal(commandOutcome(null), null);
  assert.deepEqual(commandOutcome({ state: 'ACCEPTED' }), { ok: true, text: '' });
  assert.match(commandOutcome({ state: 'REJECTED', code: 'WATER_EMPTY' }).text, /hết/);
  assert.match(commandOutcome({ state: 'EXPIRED' }).text, /hết hạn/);
  assert.match(commandOutcome({ state: 'SUPERSEDED' }).text, /mới hơn/);
  assert.match(commandOutcome({ state: 'TIMEOUT_UNKNOWN' }).text, /Chưa xác nhận/);
  assert.match(commandOutcome({ state: 'INTERRUPTED_UNKNOWN' }).text, /gián đoạn/);
  assert.equal(commandOutcome({ state: 'TIMEOUT_UNKNOWN' }).ok, false);
});

test('lượt tưới tiếp theo hiển thị bằng tiếng Việt', () => {
  assert.match(describeNext({ dayOfWeek: 1, startsAt: '2026-12-14T23:00:00Z', durationSeconds: 90 }), /Thứ Hai.*1 phút 30 giây/);
});

const NOW = Date.parse('2026-12-12T10:00:00Z');
const reading = (over = {}) => ({ time: NOW - 5000, soil: 40, temperature: 25, airHumidity: 70, light: 1000, pumpStatus: 0, waterStatus: 1, ...over });
const zone = (id, deviceId, plant = 'ot') => ({ id, name: `Khu ${id}`, plant, deviceId });

test('tổng quan: đếm khu theo tình trạng, mỗi khu theo thiết bị của nó', () => {
  const zones = [zone('1', 'A'), zone('2', 'B'), zone('3', 'C'), zone('4', 'D')];
  const entries = new Map([
    ['A', { reading: reading({ soil: 10 }) }],
    ['B', { reading: reading({ pumpStatus: 1 }), pump: normalizePump({ deviceReachable: true, pumpRunning: true, waterAvailable: true, mode: 'manual_on', remainingSeconds: 60 }, NOW) }],
    ['C', { reading: reading({ time: NOW - 10 * 60_000, waterStatus: 0 }) }],
  ]);
  assert.deepEqual(summarizeGarden(zones, entries, NOW), { total: 4, dry: 1, wet: 0, good: 1, offline: 1, noData: 1, noDevice: 0, noWater: 0, pumping: 1 });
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
  const idle = state({ reading: reading(), pump: normalizePump({ deviceReachable: true, pumpRunning: false, waterAvailable: true, mode: 'automatic' }, NOW) });
  assert.deepEqual(zonePumpControls(idle), { on: true, off: true, auto: false });
  assert.deepEqual(zonePumpControls(idle, true), { on: false, off: false, auto: false });
  const running = state({ reading: reading(), pump: normalizePump({ deviceReachable: true, pumpRunning: true, waterAvailable: true, mode: 'manual_on', remainingSeconds: 100 }, NOW) });
  assert.deepEqual(zonePumpControls(running), { on: false, off: true, auto: true });
  assert.equal(Math.round(pumpRemaining(running, NOW + 10_000)), 90);
  const empty = state({ reading: reading(), pump: normalizePump({ deviceReachable: true, pumpRunning: false, waterAvailable: false, mode: 'automatic' }, NOW) });
  assert.equal(zonePumpControls(empty).on, false);
  const willOffline = state({ reading: reading(), pump: normalizePump({ deviceReachable: false }, NOW) });
  assert.deepEqual(zonePumpControls(willOffline), { on: false, off: false, auto: false });
  assert.equal(willOffline.running, false);
});

test('mã kết quả của ESP32 có lời giải thích tiếng Việt', () => {
  assert.match(ackText('WATER_EMPTY'), /hết/);
  assert.match(ackText('LA_LUNG'), /LA_LUNG/);
  assert.equal(normalizePump(null), null);
  assert.equal(normalizePump({ remainingSeconds: -5 }).remaining, 0);
});

test('heartbeat cũ làm trạng thái bơm hết hạn dù WebSocket vừa gửi snapshot', () => {
  const z = zone('1', 'A');
  const pump = normalizePump({
    deviceReachable: true, pumpRunning: true, lastStatusReceivedAt: new Date(NOW - 44_000).toISOString(),
  }, NOW);
  const entry = { reading: reading(), pump };
  assert.equal(zoneState(z, entry, NOW).controlOnline, true);
  const expired = zoneState(z, entry, NOW + 1000);
  assert.equal(expired.controlOnline, false);
  assert.equal(expired.running, false);
  assert.equal(expired.key, 'offline');
});

test('khóa tưới tự động giữ trạng thái kết nối và có nhãn lý do dừng', () => {
  const pump = normalizePump({
    deviceReachable: true,
    pumpRunning: false,
    waterAvailable: true,
    mode: 'automatic_locked',
    stopReason: 'SOIL_NO_RESPONSE',
    lastStatusReceivedAt: new Date(NOW).toISOString(),
  }, NOW);
  const state = zoneState(zone('1', 'A'), { reading: reading(), pump }, NOW);
  assert.equal(state.controlOnline, true);
  assert.equal(zonePumpControls(state).auto, true);
  assert.equal(PUMP_MODE_NAMES[pump.mode], 'Đã khóa tưới tự động');
  for (const reason of ['SOIL_NO_RESPONSE', 'SOIL_SENSOR_FAULT', 'DEVICE_ERROR']) {
    assert.ok(STOP_NAMES[reason]);
    assert.equal(DEVICE_STOP_NAMES[reason], STOP_NAMES[reason]);
  }
});

test('khu chưa gán ESP32 được tính và cảnh báo riêng', () => {
  const zones = [zone('1', null)];
  assert.equal(zoneState(zones[0], undefined, NOW).key, 'nodevice');
  assert.equal(summarizeGarden(zones, new Map(), NOW).noDevice, 1);
  assert.match(buildZoneAlerts(zones, new Map(), NOW)[0].text, /chưa gán ESP32/);
  assert.deepEqual(zonePumpControls(zoneState(zones[0], undefined, NOW)), { on: false, off: false, auto: false });
});
