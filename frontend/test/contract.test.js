// Đối chiếu frontend với mã backend và firmware trong cùng dự án.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { ROUTES } from '../server.js';
import { createMock } from '../mock.js';
import { ACK_TEXT, LIMITS, NOTIFICATION_TITLES, SOURCE_NAMES, STATUS_NAMES, STOP_NAMES, TIME_ZONE, normalizeReading } from '../public/js/logic.js';

const at = (relative) => fileURLToPath(new URL(`../../${relative}`, import.meta.url));
const read = (relative) => readFileSync(at(relative), 'utf8');
const web = (relative) => readFileSync(new URL(`../${relative}`, import.meta.url), 'utf8');
const skip = existsSync(at('include/config.h')) ? false : 'cần đặt thư mục frontend trong Smart-Garden-main';
const java = 'smart-garden-backend/src/main/java/com/smartgarden/backend';

const fields = (name) => {
  const file = existsSync(at(`${java}/dto/${name}.java`)) ? `dto/${name}.java` : readdirSync(at(`${java}/controller`)).map((f) => `controller/${f}`)
    .find((f) => read(`${java}/${f}`).includes(`record ${name}(`));
  const source = read(`${java}/${file}`);
  const start = source.indexOf(`record ${name}(`) + name.length + 8;
  const body = source.slice(start, source.indexOf(') {', start));
  return body.split(/,(?![^<]*>)/).map((part) => part.trim().split(/\s+/).at(-1)).sort();
};

// Đọc mọi route của controller: tên biến đường dẫn đổi thành {} để so sánh.
function backendRoutes() {
  const routes = new Set();
  const strings = (text) => [...(text ?? '').matchAll(/"([^"]*)"/g)].map((m) => m[1]);
  for (const file of readdirSync(at(`${java}/controller`))) {
    const source = read(`${java}/controller/${file}`);
    const mapping = source.match(/^@RequestMapping\(([^)]*)\)/m);
    const bases = mapping ? strings(mapping[1]) : [''];
    for (const [, verb, args = ''] of source.matchAll(/@(Get|Post|Put|Patch|Delete)Mapping(?:\(([^)]*)\))?/g)) {
      const paths = strings(args);
      for (const base of bases) for (const path of (paths.length ? paths : [''])) routes.add(`${verb.toUpperCase()} ${base}${path}`.replace(/\{[^}]+\}/g, '{}'));
    }
  }
  return routes;
}

test('mọi API web gọi đều có trong controller của backend', { skip }, () => {
  const routes = backendRoutes();
  for (const route of ROUTES) assert.ok(routes.has(route.replace(/\{[^}]+\}/g, '{}')), `Backend chưa có: ${route}`);
});

test('dữ liệu giả lập có đúng các trường của backend', { skip }, () => {
  let time = Date.parse('2026-11-28T05:00:00Z');
  const mock = createMock(() => time);
  const login = mock.handle('POST', new URL('/api/auth/login', 'http://x'), { email: 'demo@example.com', password: 'demo12345' }).body;
  same(login, 'AuthResponse');
  const bearer = `Bearer ${login.accessToken}`;
  const call = (method, path, body) => mock.handle(method, new URL(path, 'http://x'), body, bearer);
  const same2 = (object, name, extra = []) => assert.deepEqual(Object.keys(object).sort(), [...fields(name), ...extra].sort(), name);

  const devices = call('GET', '/api/devices').body;
  same2(devices[0], 'DeviceResponse');
  const gardens = call('GET', '/api/gardens').body;
  assert.deepEqual(Object.keys(gardens[0]).sort(), ['createdAt', 'deviceId', 'id', 'latestReading', 'name', 'nextWatering', 'pump'].sort());
  same2(gardens[0].latestReading, 'LatestSensorReadingResponse');
  same2(gardens[0].pump, 'PumpStatusResponse', ['pump']);
  const command = call('POST', '/api/gardens/1/pump/on', { durationSeconds: 60 });
  assert.equal(command.status, 202);
  same2(command.body, 'DeviceCommandResponse');
  time += 3000;
  assert.equal(call('GET', `/api/gardens/1/commands/${command.body.commandId}`).body.state, 'ACCEPTED');
  same2(call('GET', '/api/gardens').body[0].pump.activeRun, 'ActiveRunResponse');
  assert.equal(call('POST', '/api/gardens/1/schedules', { daysOfWeek: [1], startTime: '06:00', durationSeconds: 60 }).status, 201);
  same2(call('GET', '/api/gardens/1/schedules').body[0], 'ScheduleResponse');
  same2(call('GET', '/api/gardens/1/schedules/next').body, 'NextWateringResponse');
  const range = 'from=2026-11-22&to=2026-11-28';
  const stats = '/api/devices/ESP32-A4F00F658C48/statistics';
  const sensors = call('GET', `${stats}/sensors?${range}`).body;
  same2(sensors, 'SensorStatisticsResponse');
  same2(sensors.series[0], 'SensorSeriesPoint');
  same2(sensors.summary, 'SensorSummary');
  const watering = call('GET', `${stats}/watering?${range}`).body;
  same2(watering, 'WateringStatisticsResponse');
  same2(watering.byDay[0], 'DayWateringStat');
  same2(watering.bySource[0], 'SourceStat');
  same2(call('GET', `${stats}/watering/runs?${range}`).body[0], 'WateringRunResponse');
  same2(call('GET', '/api/devices/ESP32-A4F00F658C48/notifications').body[0], 'NotificationResponse');
  same2(mock.handle('GET', new URL('/api/weather/forecast', 'http://x')).body, 'WeatherForecastResponse');
  const parsed = normalizeReading(gardens[0].latestReading);
  assert.equal(Object.keys(parsed).length, fields('LatestSensorReadingResponse').length);

  function same(object, name) { assert.deepEqual(Object.keys(object).sort(), fields(name).sort(), name); }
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
  const port = yaml.match(/SERVER_PORT:(\d+)/)[1];
  assert.ok(web('server.js').includes(`localhost:${port}`));
  const html = web('public/index.html');
  assert.ok(html.includes(`tối đa ${LIMITS.maxRunSeconds / 60} phút`));
  assert.ok(html.includes(`nghỉ ${LIMITS.cooldownSeconds} giây`));
  assert.ok(html.includes(`max="${LIMITS.maxRunSeconds}"`));
});

test('mã ACK trong docs/mqtt-control.md đều có lời giải thích', { skip: existsSync(at('docs/mqtt-control.md')) ? false : 'chưa có docs/mqtt-control.md' }, () => {
  const section = read('docs/mqtt-control.md').split('Các mã:')[1].split('##')[0];
  const codes = [...section.matchAll(/`([A-Z_]+)`/g)].map((m) => m[1]);
  assert.ok(codes.length >= 8);
  for (const code of codes) assert.ok(code in ACK_TEXT, code);
});
