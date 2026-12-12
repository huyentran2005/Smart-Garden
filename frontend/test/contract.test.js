// Đối chiếu frontend với mã backend và firmware trong cùng dự án.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { ROUTES, PLANNED_ROUTES } from '../server.js';
import { createMock } from '../mock.js';
import { ACK_TEXT, LIMITS, NOTIFICATION_TITLES, SOURCE_NAMES, STATUS_NAMES, STOP_NAMES, TIME_ZONE, normalizeReading } from '../public/js/logic.js';

const at = (relative) => fileURLToPath(new URL(`../../${relative}`, import.meta.url));
const read = (relative) => readFileSync(at(relative), 'utf8');
const web = (relative) => readFileSync(new URL(`../${relative}`, import.meta.url), 'utf8');
const skip = existsSync(at('include/config.h')) ? false : 'cần đặt thư mục frontend trong Smart-Garden-main';
const java = 'smart-garden-backend/src/main/java/com/smartgarden/backend';

const fields = (name) => {
  const source = read(`${java}/dto/${name}.java`);
  const body = source.slice(source.indexOf(`record ${name}(`) + name.length + 8, source.indexOf(') {'));
  return body.split(/,(?![^<]*>)/).map((part) => part.trim().split(/\s+/).at(-1)).sort();
};

test('danh sách API khớp đúng các controller', { skip }, () => {
  const routes = [];
  for (const file of readdirSync(at(`${java}/controller`))) {
    const source = read(`${java}/controller/${file}`);
    const base = source.match(/@RequestMapping\("([^"]+)"\)/)[1];
    for (const [, verb, path = ''] of source.matchAll(/@(Get|Post|Put|Patch|Delete)Mapping(?:\("([^"]*)"\))?/g)) {
      routes.push(`${verb.toUpperCase()} ${base}${path}`);
    }
  }
  assert.deepEqual([...ROUTES].sort(), routes.sort());
});

test('dữ liệu giả lập có đúng các trường của backend', { skip }, () => {
  const mock = createMock(() => Date.parse('2026-11-28T05:00:00Z'));
  const call = (method, path, body) => mock.handle(method, new URL(path, 'http://x'), body).body;
  const same = (object, name) => assert.deepEqual(Object.keys(object).sort(), fields(name), name);
  same(call('GET', '/api/sensor-readings/latest'), 'LatestSensorReadingResponse');
  const status = call('POST', '/api/pump/on', { durationSeconds: 60 });
  same(status, 'PumpStatusResponse');
  same(status.activeRun, 'ActiveRunResponse');
  same(call('POST', '/api/schedules', { daysOfWeek: [1], startTime: '06:00', durationSeconds: 60 })[0], 'ScheduleResponse');
  same(call('GET', '/api/schedules/next'), 'NextWateringResponse');
  const range = 'from=2026-11-22&to=2026-11-28';
  const sensors = call('GET', `/api/statistics/sensors?${range}`);
  same(sensors, 'SensorStatisticsResponse');
  same(sensors.series[0], 'SensorSeriesPoint');
  same(sensors.summary, 'SensorSummary');
  const watering = call('GET', `/api/statistics/watering?${range}`);
  same(watering, 'WateringStatisticsResponse');
  same(watering.byDay[0], 'DayWateringStat');
  same(watering.bySource[0], 'SourceStat');
  same(call('GET', `/api/statistics/watering/runs?${range}`)[0], 'WateringRunResponse');
  same(call('GET', '/api/weather/forecast'), 'WeatherForecastResponse');
  same(call('GET', '/api/notifications')[0], 'NotificationResponse');
  const reading = normalizeReading(call('GET', '/api/sensor-readings/latest'));
  assert.equal(Object.keys(reading).length, fields('LatestSensorReadingResponse').length);
});

test('mọi giá trị liệt kê đều có tên tiếng Việt', { skip }, () => {
  const values = (name) => read(`${java}/entity/${name}.java`).match(/\{([^}]*)\}/s)[1].match(/[A-Z_]+/g).sort();
  assert.deepEqual(Object.keys(SOURCE_NAMES).sort(), values('WateringSource'));
  assert.deepEqual(Object.keys(STATUS_NAMES).sort(), values('WateringStatus'));
  assert.deepEqual(Object.keys(STOP_NAMES).sort(), values('StopReason'));
  assert.deepEqual(Object.keys(NOTIFICATION_TITLES).sort(), values('NotificationType'));
});

test('ngưỡng, giới hạn, múi giờ và cổng khớp cấu hình', { skip }, () => {
  const config = read('include/config.h');
  const value = (name) => parseFloat(config.match(new RegExp(`#define ${name}\\s+([\\d.]+)`))[1]);
  const yaml = read('smart-garden-backend/src/main/resources/application.yaml');
  const setting = (name) => Number(yaml.match(new RegExp(`\\$\\{${name}:(\\d+)\\}`))[1]);
  assert.deepEqual(LIMITS, {
    soilOn: value('PUMP_ON_SOIL_PERCENT'), soilOff: value('PUMP_OFF_SOIL_PERCENT'),
    maxRunSeconds: value('PUMP_MAX_RUN_TIME') / 1000, cooldownSeconds: value('PUMP_COOLDOWN_TIME') / 1000,
  });
  assert.equal(LIMITS.maxRunSeconds, setting('PUMP_MAX_RUN_SECONDS'));
  assert.equal(LIMITS.cooldownSeconds, setting('PUMP_COOLDOWN_SECONDS'));
  assert.ok(yaml.includes(`APP_TIMEZONE:${TIME_ZONE}`));
  const port = yaml.match(/port:\s*(\d+)/)[1];
  assert.ok(web('server.js').includes(`localhost:${port}`));
  const html = web('public/index.html');
  assert.ok(html.includes(`tối đa ${LIMITS.maxRunSeconds / 60} phút`));
  assert.ok(html.includes(`nghỉ ${LIMITS.cooldownSeconds} giây`));
  assert.ok(html.includes(`max="${LIMITS.maxRunSeconds}"`));
});

test('API thiết bị đang chờ backend: khớp docs/multi-device.md, chưa có controller', { skip }, () => {
  const docs = read('docs/multi-device.md');
  const controllers = readdirSync(at(`${java}/controller`)).map((f) => read(`${java}/controller/${f}`)).join('\n');
  for (const route of PLANNED_ROUTES) {
    const path = route.split(' ')[1];
    // Tài liệu của nhóm gọi tham số này là {id}, frontend gọi là {deviceId}: cùng một thứ.
    assert.ok(docs.includes(path.replace('{deviceId}', '{id}')) || docs.includes(path), path);
    // Khi backend làm xong, controller xuất hiện: chuyển route sang ROUTES để test ở trên kiểm tra.
    assert.ok(!controllers.includes('/api/devices'), 'Backend đã có API thiết bị: chuyển PLANNED_ROUTES sang ROUTES.');
  }
});

test('mã ACK trong docs/mqtt-control.md đều có lời giải thích', { skip: existsSync(at('docs/mqtt-control.md')) ? false : 'chưa có docs/mqtt-control.md' }, () => {
  const section = read('docs/mqtt-control.md').split('Các mã:')[1].split('##')[0];
  const codes = [...section.matchAll(/`([A-Z_]+)`/g)].map((m) => m[1]);
  assert.ok(codes.length >= 8);
  for (const code of codes) assert.ok(code in ACK_TEXT, code);
});
