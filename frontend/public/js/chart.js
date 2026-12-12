// Biểu đồ SVG một đại lượng, một trục, đọc được giá trị bằng chuột hoặc phím mũi tên.
import { h } from './dom.js';

const NS = 'http://www.w3.org/2000/svg';
const PAD = { top: 10, right: 12, bottom: 24, left: 50 };
const HEIGHT = 200;

function el(name, attrs, parent) {
  const node = document.createElementNS(NS, name);
  for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, v);
  parent.append(node);
  return node;
}

function scaleFor(min, max) {
  if (min === max) { min -= 1; max += 1; }
  const rough = (max - min) / 4;
  const power = 10 ** Math.floor(Math.log10(rough));
  const step = [1, 2, 5, 10].find((m) => m * power >= rough) * power;
  return { min: Math.floor(min / step) * step, max: Math.ceil(max / step) * step, step };
}

// segments: [[{ value, label, time }]]; bars: vẽ cột từ 0.
export function drawChart(host, segments, { unit, color, bars = false }) {
  const points = segments.flat();
  host.replaceChildren();
  if (!points.length) {
    host.append(h('p', { className: 'chart-empty' }, 'Chưa có số liệu trong khoảng này.'));
    return;
  }
  const width = Math.max(260, host.clientWidth);
  const values = points.map((p) => p.value);
  const scale = scaleFor(bars ? 0 : Math.min(...values), bars ? Math.max(1, ...values) : Math.max(...values));
  const first = points[0].time;
  const last = points.at(-1).time;
  const inner = width - PAD.left - PAD.right;
  const slot = inner / points.length;
  const x = bars
    ? (_, i) => PAD.left + slot * (i + 0.5)
    : (p) => PAD.left + (last === first ? inner / 2 : (p.time - first) / (last - first) * inner);
  const y = (v) => HEIGHT - PAD.bottom - (v - scale.min) / (scale.max - scale.min) * (HEIGHT - PAD.top - PAD.bottom);
  const number = (v) => v.toLocaleString('vi-VN', { maximumFractionDigits: 1 });

  const svg = document.createElementNS(NS, 'svg');
  for (const [k, v] of Object.entries({ width, height: HEIGHT, viewBox: `0 0 ${width} ${HEIGHT}`, tabindex: 0, role: 'img',
    'aria-label': `Từ ${number(Math.min(...values))} đến ${number(Math.max(...values))} ${unit}. Dùng phím mũi tên để đọc từng điểm.` })) {
    svg.setAttribute(k, v);
  }
  for (let v = scale.min; v <= scale.max + scale.step / 2; v += scale.step) {
    el('line', { class: 'grid', x1: PAD.left, x2: width - PAD.right, y1: y(v), y2: y(v) }, svg);
    el('text', { class: 'tick', x: PAD.left - 8, y: y(v) + 4, 'text-anchor': 'end' }, svg).textContent = number(v);
  }
  const ticks = [...new Set([0, Math.floor((points.length - 1) / 2), points.length - 1])];
  for (const i of ticks) {
    const anchor = points.length === 1 ? 'middle' : i === 0 ? 'start' : i === points.length - 1 ? 'end' : 'middle';
    el('text', { class: 'tick', x: x(points[i], i), y: HEIGHT - 6, 'text-anchor': anchor }, svg).textContent = points[i].label;
  }
  if (bars) {
    points.forEach((p, i) => {
      const w = Math.max(2, Math.min(40, slot - 2));
      el('rect', { x: x(p, i) - w / 2, y: y(p.value), width: w, height: Math.max(0, y(0) - y(p.value)), rx: 3, style: `fill:${color}` }, svg);
    });
  } else {
    for (const segment of segments) {
      if (segment.length === 1) el('circle', { cx: x(segment[0]), cy: y(segment[0].value), r: 4, style: `fill:${color}` }, svg);
      else el('path', { class: 'line', style: `stroke:${color}`, d: segment.map((p, i) => `${i ? 'L' : 'M'}${x(p)},${y(p.value)}`).join('') }, svg);
    }
  }
  const cross = el('line', { class: 'cross', y1: PAD.top, y2: HEIGHT - PAD.bottom, visibility: 'hidden' }, svg);
  const tip = h('div', { className: 'tooltip', hidden: true });
  let index = points.length - 1;
  const show = (i) => {
    index = Math.max(0, Math.min(points.length - 1, i));
    const p = points[index];
    const px = x(p, index);
    cross.setAttribute('x1', px);
    cross.setAttribute('x2', px);
    cross.setAttribute('visibility', 'visible');
    tip.hidden = false;
    tip.replaceChildren(h('strong', {}, `${number(p.value)} ${unit}`), p.detail ?? p.label);
    tip.style.left = `${Math.max(0, Math.min(width - tip.offsetWidth, px - tip.offsetWidth / 2))}px`;
  };
  const hide = () => { tip.hidden = true; cross.setAttribute('visibility', 'hidden'); };
  svg.addEventListener('pointermove', (event) => {
    const px = event.clientX - svg.getBoundingClientRect().left;
    let best = 0;
    points.forEach((p, i) => { if (Math.abs(x(p, i) - px) < Math.abs(x(points[best], best) - px)) best = i; });
    show(best);
  });
  svg.addEventListener('pointerleave', hide);
  svg.addEventListener('blur', hide);
  svg.addEventListener('focus', () => show(index));
  svg.addEventListener('keydown', (event) => {
    const move = { ArrowLeft: -1, ArrowRight: 1 }[event.key];
    if (move) { event.preventDefault(); show(index + move); }
  });
  host.append(svg, tip);
}
