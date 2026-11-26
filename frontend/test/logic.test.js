import test from 'node:test';
import assert from 'node:assert/strict';
import { normalizeReading, soilState, buildAlerts, pumpError, tankState } from '../public/js/logic.js';

const at = (time, extra = {}) => ({
  time, temperature: 28, airHumidity: 70, soil: 40, light: 100, pumpStatus: 0, ...extra,
});

test('đọc đúng dữ liệu backend, trường thiếu thành null', () => {
  const r = normalizeReading({ recordedAt: '2026-11-25T05:00:00Z', soil: 41.5, light: null });
  assert.equal(r.soil, 41.5);
  assert.equal(r.light, null);
  assert.equal(r.temperature, null);
  assert.equal(normalizeReading({}), null);
  assert.equal(normalizeReading(null), null);
});

test('ngưỡng độ ẩm đất khớp firmware', () => {
  assert.equal(soilState(29.9).key, 'dry');
  assert.equal(soilState(30).key, 'ok');
  assert.equal(soilState(45).key, 'wet');
  assert.equal(soilState(0).key, 'dry');
  assert.equal(soilState(null).key, 'unknown');
});

test('cảnh báo hết nước, dữ liệu cũ, tự động tạm dừng', () => {
  const alerts = buildAlerts({
    latest: at(0, { soil: 20 }), pump: { waterAvailable: false, mode: 'manual_off' },
    backendError: false, now: 10 * 60_000,
  });
  assert.equal(alerts.length, 3);
  assert.equal(buildAlerts({ latest: at(1000), pump: null, backendError: false, now: 2000 }).length, 0);
});

test('thông báo lỗi bơm', () => {
  assert.match(pumpError(409, { message: 'water tank is empty' }), /hết nước/);
  assert.match(pumpError(401), /PUMP_API_KEY/);
  assert.match(pumpError(502), /ESP32/);
});

test('trạng thái bình nước', () => {
  assert.equal(tankState({ waterAvailable: true }).text, 'Còn nước');
  assert.equal(tankState({ waterAvailable: false }).key, 'empty');
  assert.equal(tankState(null).key, 'unknown');
});
