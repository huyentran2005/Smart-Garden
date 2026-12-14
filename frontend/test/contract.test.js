// Đối chiếu frontend với mã backend và firmware trong cùng dự án.
// Nếu nhóm đổi API hoặc ngưỡng mà web chưa đổi theo, kiểm thử này sẽ báo lỗi.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { LIMITS, normalizeReading, pumpError, pumpSuccess } from '../public/js/logic.js';

const at = (relative) => fileURLToPath(new URL(`../../${relative}`, import.meta.url));
const read = (relative) => readFileSync(at(relative), 'utf8');
const web = (relative) => readFileSync(new URL(`../${relative}`, import.meta.url), 'utf8');
const skip = existsSync(at('include/config.h')) ? false : 'cần đặt thư mục frontend trong Smart-Garden-main';
const java = 'smart-garden-backend/src/main/java/com/smartgarden/backend';

test('trường dữ liệu khớp LatestSensorReadingResponse', { skip }, () => {
  const record = read(`${java}/dto/LatestSensorReadingResponse.java`).match(/record \w+\(([^)]*)\)/s)[1];
  const fields = record.split(',').map((part) => part.trim().split(/\s+/)[1]);
  const sample = Object.fromEntries(fields.map((f) => [f, f === 'recordedAt' ? '2026-11-25T09:00:00Z' : 1]));
  const reading = normalizeReading(sample);
  assert.deepEqual(Object.keys(reading).sort(), fields.map((f) => (f === 'recordedAt' ? 'time' : f)).sort());
  assert.ok(Object.values(reading).every((v) => v !== null));
});

test('đường dẫn và cổng khớp backend', { skip }, () => {
  const controller = read(`${java}/controller/SensorReadingController.java`);
  const path = controller.match(/@RequestMapping\("([^"]+)"\)/)[1] + controller.match(/@GetMapping\("([^"]+)"\)/)[1];
  assert.ok(web('public/js/api.js').includes(`'${path}'`));
  assert.ok(web('server.js').includes(`'GET ${path}'`));
  const port = read('smart-garden-backend/src/main/resources/application.yaml').match(/port:\s*(\d+)/)[1];
  assert.ok(web('server.js').includes(`localhost:${port}`));
  assert.ok(web('.env.example').includes(`localhost:${port}`));
});

test('API bơm, khóa và trạng thái khớp ESP32', { skip }, () => {
  const api = read('src/pump_api.cpp');
  const routes = [...api.matchAll(/"(\/api\/pump[^"]*)",\s*HTTP_(GET|POST)/g)].map((m) => `'${m[2]} ${m[1]}'`);
  assert.equal(routes.length, 4);
  for (const route of routes) assert.ok(web('server.js').includes(route), route);
  assert.ok(api.includes('X-API-Key') && web('server.js').includes('X-API-Key'));
  for (const key of ['pump', 'waterAvailable', 'mode']) assert.ok(api.includes(`\\"${key}\\":`), key);
  const main = read('src/main.cpp');
  for (const mode of ['automatic', 'manual_on', 'manual_off']) {
    assert.ok(main.includes(`"${mode}"`) && web('public/js/app.js').includes(mode), mode);
  }
});

test('mọi thông báo của ESP32 đều có bản tiếng Việt', { skip }, () => {
  const results = [...read('src/main.cpp').matchAll(/return \{(true|false), "([^"]+)"\}/g)];
  assert.ok(results.length >= 6);
  for (const [, accepted, message] of results) {
    const text = accepted === 'true' ? pumpSuccess({ message }) : pumpError(409, { message });
    assert.doesNotMatch(text, /Đã thực hiện lệnh|mã 409/, message);
  }
});

test('ngưỡng và thời gian bơm khớp config.h', { skip }, () => {
  const config = read('include/config.h');
  const value = (name) => parseFloat(config.match(new RegExp(`#define ${name}\\s+([\\d.]+)`))[1]);
  assert.deepEqual(LIMITS, {
    soilOn: value('PUMP_ON_SOIL_PERCENT'),
    soilOff: value('PUMP_OFF_SOIL_PERCENT'),
    maxRunSeconds: value('PUMP_MAX_RUN_TIME') / 1000,
    cooldownSeconds: value('PUMP_COOLDOWN_TIME') / 1000,
  });
  const html = web('public/index.html');
  const css = web('public/styles.css');
  assert.ok(html.includes(`dưới ${LIMITS.soilOn}% và dừng khi đạt ${LIMITS.soilOff}%`));
  assert.ok(html.includes(`tối đa ${LIMITS.maxRunSeconds} giây, nghỉ ${LIMITS.cooldownSeconds} giây`));
  assert.ok(css.includes(`.mark-on { bottom: ${LIMITS.soilOn}%; }`));
  assert.ok(css.includes(`.mark-off { bottom: ${LIMITS.soilOff}%; }`));
});
