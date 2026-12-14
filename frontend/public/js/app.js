import * as api from './api.js';
import {
  LIMITS, STALE_AFTER_MS, normalizeReading, soilState, relativeTime,
  pumpError, pumpSuccess, buildAlerts, tankState, pumpChangeMessage,
} from './logic.js';

const $ = (id) => document.getElementById(id);

const state = {
  latest: null,
  backendError: false,
  pump: null,
  knownPump: null, // trạng thái đọc được gần nhất, kể cả khi vừa mất kết nối
  pumpProblem: null,
  busy: false,
};

const format = (v, digits = 1) => (v === null || v === undefined
  ? '–'
  : v.toLocaleString('vi-VN', { maximumFractionDigits: digits }));

function setText(id, text) {
  const node = $(id);
  if (node.textContent !== text) node.textContent = text;
}

function renderReading() {
  const r = state.latest;
  const now = Date.now();
  const stale = !r || state.backendError || now - r.time > STALE_AFTER_MS;
  document.body.classList.toggle('stale', stale);
  setText('connection', state.backendError ? 'Mất kết nối backend'
    : !r ? 'Đang chờ số đo đầu tiên'
    : `Cập nhật ${relativeTime(r.time, now)}`);

  setText('soil-value', format(r?.soil));
  setText('soil-state', soilState(r?.soil ?? null).text);
  $('soil-gauge').style.setProperty('--level', `${Math.max(0, Math.min(100, r?.soil ?? 0))}%`);
  $('soil-state').dataset.level = { dry: 'warning', unknown: 'unknown' }[soilState(r?.soil ?? null).key] ?? 'good';
  $('soil-gauge').dataset.state = soilState(r?.soil ?? null).key;
  setText('temperature', format(r?.temperature));
  setText('air-humidity', format(r?.airHumidity));
  setText('light', format(r?.light, 0));
}

function renderPump() {
  const pump = state.pump;
  const card = $('pump');
  const running = pump ? pump.pump : null;
  card.dataset.running = String(running === true);

  if (pump) {
    setText('pump-state', running ? 'Đang bơm' : 'Đang tắt');
    setText('pump-mode', {
      automatic: 'Tưới tự động đang bật',
      manual_on: `Bật thủ công, tự ngắt sau tối đa ${LIMITS.maxRunSeconds} giây`,
      manual_off: 'Tưới tự động đang tạm dừng',
    }[pump.mode] ?? 'Không rõ chế độ');
  } else {
    const last = state.latest?.pumpStatus;
    setText('pump-state', 'Chưa kết nối');
    setText('pump-mode', last === 0 || last === 1
      ? `Số đo gần nhất ghi bơm ${last ? 'đang chạy' : 'đang tắt'}.`
      : 'Chưa biết trạng thái bơm.');
  }
  const tank = tankState(pump);
  setText('water', tank.text);
  setText('water-note', tank.note);
  $('water').dataset.level = tank.key;
  $('tank-gauge').dataset.state = tank.key;
  setText('pump-problem', state.pumpProblem ?? '');

  $('btn-on').disabled = state.busy || !pump || running || !pump.waterAvailable;
  // Nút tắt luôn bấm được, kể cả khi không đọc được trạng thái.
  $('btn-off').disabled = state.busy;
  $('btn-auto').disabled = state.busy || !pump || pump.mode === 'automatic';
}

let alertSignature = '';
function renderAlerts() {
  const alerts = buildAlerts({ ...state, now: Date.now() });
  // Chỉ dựng lại khi đổi loại cảnh báo, để trình đọc màn hình không đọc lặp.
  const signature = alerts.map((a) => a.text.replace(/\(.*?\)/, '')).join('|');
  const list = $('alerts');
  if (signature !== alertSignature) {
    alertSignature = signature;
    list.replaceChildren(...alerts.map((a) => {
      const item = document.createElement('li');
      item.dataset.level = a.level;
      return item;
    }));
  }
  alerts.forEach((a, i) => {
    if (list.children[i].textContent !== a.text) list.children[i].textContent = a.text;
  });
}

function render() {
  renderReading();
  renderPump();
  renderAlerts();
}

async function refreshReading() {
  const response = await api.getLatest();
  const reading = response.ok ? normalizeReading(response.body) : null;
  // 404: backend chạy tốt nhưng cơ sở dữ liệu chưa có số đo.
  state.backendError = !reading && response.status !== 404;
  if (reading) {
    state.latest = reading;
  }
  render();
}

let resultTimer;
function showResult(text, level = '', clearAfter = 0) {
  clearTimeout(resultTimer);
  setText('pump-result', text);
  $('pump-result').dataset.level = level;
  if (clearAfter) resultTimer = setTimeout(() => showResult(''), clearAfter);
}

let pumpVersion = 0;
async function refreshPump() {
  if (state.busy) return;
  const version = pumpVersion;
  const response = await api.getPump();
  if (version !== pumpVersion) return; // bỏ kết quả cũ hơn lệnh vừa gửi
  if (response.ok && typeof response.body?.pump === 'boolean') {
    const change = pumpChangeMessage(state.knownPump, response.body);
    if (change !== null) showResult(change);
    state.pump = state.knownPump = response.body;
    state.pumpProblem = null;
  } else {
    state.pump = null;
    state.pumpProblem = pumpError(response.status, response.body);
  }
  renderPump();
  renderAlerts();
}

async function command(name) {
  state.busy = true;
  pumpVersion++;
  showResult('Đang gửi lệnh…');
  renderPump();
  const response = await api.sendPump(name);
  if (typeof response.body?.pump === 'boolean') {
    state.pump = state.knownPump = response.body;
    state.pumpProblem = null;
  }
  // Thông báo lỗi chỉ đúng tại thời điểm bấm nên tự ẩn sau 10 giây.
  if (response.ok) showResult(pumpSuccess(response.body), 'good');
  else showResult(pumpError(response.status, response.body), 'critical', 10_000);
  state.busy = false;
  render();
}

// Chờ xong lượt trước mới hẹn lượt sau, tránh dồn yêu cầu vào ESP32.
function poll(task, interval) {
  const run = async () => {
    if (!document.hidden) await task();
    setTimeout(run, interval);
  };
  run();
}

async function start() {

  for (const name of ['on', 'off', 'auto']) $(`btn-${name}`).addEventListener('click', () => command(name));
  render();
  poll(refreshReading, 10_000);
  poll(refreshPump, 3_000);
  setInterval(() => { renderReading(); renderAlerts(); }, 1000);
}

start();
