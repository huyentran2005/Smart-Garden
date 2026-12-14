// Giả lập backend và ESP32 để làm giao diện khi chưa có phần cứng.
// Chỉ chạy với `npm run demo`.
const STEP = 20_000;

export function createMock(now = () => Date.now()) {
  const readings = [];
  const pump = { on: false, mode: 'automatic', startedAt: 0, stoppedAt: -Infinity, water: true };
  let soil = 52;
  let time = now() - 24 * 3600_000;

  const wave = (t, offset) => Math.sin((new Date(t).getHours() + new Date(t).getMinutes() / 60 - offset) / 24 * 2 * Math.PI);
  const round = (v) => Math.round(v * 10) / 10;

  function sample(t, running) {
    soil = running ? Math.min(70, soil + 6) : Math.max(15, soil - 0.025 - Math.max(0, wave(t, 8)) * 0.03);
    return {
      recordedAt: new Date(t).toISOString(),
      temperature: round(27 + 4 * wave(t, 8) + Math.random() * 0.4),
      airHumidity: round(70 - 14 * wave(t, 8) + Math.random()),
      soil: round(soil),
      light: Math.round(Math.max(0, wave(t, 6)) * 9000 + Math.random() * 40),
      pumpStatus: running ? 1 : 0,
    };
  }

  function stop(at) {
    if (pump.on) pump.stoppedAt = at;
    pump.on = false;
  }

  function advance() {
    const current = now();
    if (pump.on && current - pump.startedAt >= 30_000) {
      stop(pump.startedAt + 30_000);
      if (pump.mode === 'manual_on') pump.mode = 'manual_off';
    }
    while (time <= current) {
      const history = current - time > STEP;
      if (history && soil < 30) soil = 47; // lần tưới tự động trong quá khứ
      if (!history && pump.mode === 'automatic') {
        if (soil >= 45) stop(current);
        else if (soil < 30 && !pump.on && current - pump.stoppedAt >= 60_000) {
          pump.on = true;
          pump.startedAt = current;
        }
      }
      readings.push(sample(time, !history && pump.on));
      time += STEP;
    }
    if (readings.length > 8000) readings.splice(0, readings.length - 8000);
  }

  const status = (message) => ({
    pump: pump.on, waterAvailable: pump.water, mode: pump.mode, ...(message && { message }),
  });

  function handle(method, url) {
    advance();
    const route = `${method} ${url.pathname}`;
    if (route === 'GET /api/sensor-readings/latest') return { status: 200, body: readings.at(-1) };
    if (route === 'GET /api/pump') return { status: 200, body: status() };
    if (route === 'POST /api/pump/off') {
      pump.mode = 'manual_off';
      stop(now());
      return { status: 200, body: status('pump turned off') };
    }
    if (route === 'POST /api/pump/auto') {
      pump.mode = 'automatic';
      return { status: 200, body: status('automatic mode enabled') };
    }
    if (route === 'POST /api/pump/on') {
      if (!pump.water) return { status: 409, body: status('water tank is empty') };
      if (!pump.on && now() - pump.stoppedAt < 60_000) return { status: 409, body: status('pump is cooling down') };
      if (!pump.on) pump.startedAt = now();
      pump.on = true;
      pump.mode = 'manual_on';
      return { status: 200, body: status('pump turned on') };
    }
    return { status: 404, body: { error: 'not found' } };
  }

  return { handle, pump };
}
