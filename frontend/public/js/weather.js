// Dự báo thời tiết từ backend (nguồn Open-Meteo).
import * as api from './api.js';
import { $, setText, h, table } from './dom.js';
import { errorText, format, formatTime } from './logic.js';

export async function refreshWeather() {
  const response = await api.getWeather();
  if (!response.ok || !response.body) {
    const text = errorText(response);
    setText('weather-home', text);
    setText('weather-message', text);
    $('weather-message').dataset.level = 'critical';
    return;
  }
  const w = response.body;
  const now = w.current
    ? `${format(w.current.temperature)} °C, ${w.current.description ?? 'không rõ'}, độ ẩm ${format(w.current.humidity, 0)}%`
    : 'Chưa có dữ liệu hiện tại.';
  setText('weather-home', w.stale ? `${now} (dữ liệu cũ)` : now);
  setText('weather-now', now);
  setText('weather-title', `Thời tiết ${w.location}`);
  $('weather-message').dataset.level = '';
  setText('weather-message', w.stale
    ? `Nguồn dự báo đang lỗi, hiển thị dữ liệu lấy lúc ${formatTime(w.fetchedAt)}.`
    : `Cập nhật lúc ${formatTime(w.fetchedAt)}.`);
  $('daily').replaceChildren(...(w.daily ?? []).map((d) => h('div', {},
    d.date.split('-').reverse().join('/'),
    h('strong', {}, `${format(d.temperatureMin)} – ${format(d.temperatureMax)} °C`),
    d.description ?? '',
    h('span', {}, `Khả năng mưa ${format(d.precipitationProbabilityMax, 0)}%, lượng ${format(d.precipitationSum)} mm`))));
  table($('hourly-table'), ['Thời gian', 'Nhiệt độ (°C)', 'Khả năng mưa (%)', 'Lượng mưa (mm)', 'Trời'],
    (w.hourly ?? []).map((x) => [formatTime(x.time), format(x.temperature), format(x.precipitationProbability, 0), format(x.precipitation), x.description ?? '']),
    'Chưa có dự báo theo giờ.');
  setText('attribution', w.attribution);
}
