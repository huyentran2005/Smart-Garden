// Ô chọn khu cho các trang theo từng khu (Lịch tưới, Thống kê). Dùng chung khu đang chọn với trang Khu vườn.
import * as garden from './garden.js';
import { $, h } from './dom.js';

export function bindPicker(id, onChange) {
  const select = $(id);
  let signature = '';
  const render = () => {
    const zones = garden.getZones().filter((z) => z.deviceId);
    const next = zones.map((z) => `${z.id}|${z.name}`).join(';');
    const chosen = garden.pickZone(true)?.id ?? '';
    if (next !== signature) {
      signature = next;
      select.replaceChildren(...(zones.length ? zones.map((z) => h('option', { value: z.id, textContent: z.name }))
        : [h('option', { value: '', textContent: garden.isLoaded() ? 'Chưa có khu nào gán ESP32' : 'Đang tải…' })]));
      select.disabled = !zones.length;
    }
    if (select.value !== chosen) select.value = chosen;
  };
  select.addEventListener('change', () => { garden.select(select.value); onChange(); });
  garden.subscribe(render);
  return render;
}
