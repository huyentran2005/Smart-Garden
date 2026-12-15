export const $ = (id) => document.getElementById(id);

export function setText(id, text) {
  const node = $(id);
  if (node.textContent !== text) node.textContent = text;
}

// Tạo phần tử; chuỗi luôn được chèn dạng văn bản, không phải HTML.
export function h(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  // Tên có dấu gạch ngang (data-*, aria-*) phải đặt bằng setAttribute, gán thẳng sẽ không có tác dụng.
  for (const [key, value] of Object.entries(props)) {
    if (key.includes('-')) node.setAttribute(key, value);
    else node[key] = value;
  }
  node.append(...children.filter((c) => c !== null && c !== undefined && c !== false));
  return node;
}

export function table(node, headers, rows, emptyText) {
  if (!rows.length) {
    node.replaceChildren(h('tbody', {}, h('tr', {}, h('td', {}, emptyText))));
    return;
  }
  node.replaceChildren(
    h('thead', {}, h('tr', {}, ...headers.map((t) => h('th', {}, t)))),
    h('tbody', {}, ...rows.map((row) => h('tr', {}, ...row.map((t) => h('td', {}, String(t)))))),
  );
}
