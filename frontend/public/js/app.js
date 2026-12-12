// Chuyển trang và lên lịch cập nhật dữ liệu.
import { initOverview } from './overview.js';
import { refreshGarden } from './garden.js';
import { initSchedules, refreshSchedules, refreshNext } from './schedules.js';
import { initStats, refreshStats } from './stats.js';
import { initZones, showZones } from './zones.js';
import { initAuth, initLogout } from './auth.js';
import { currentUser } from './accounts.js';
import { initDevices, refreshDevices } from './devices.js';
import { refreshWeather } from './weather.js';
import { initNotifications, refreshNotifications, refreshUnread } from './notifications.js';

const PAGES = {
  'tong-quan': null,
  'thiet-bi': refreshDevices,
  'khu-vuon': showZones,
  'lich-tuoi': refreshSchedules,
  'thong-ke': refreshStats,
  'thoi-tiet': refreshWeather,
  'thong-bao': refreshNotifications,
};
const current = () => (location.hash.slice(1) in PAGES ? location.hash.slice(1) : 'tong-quan');

function showPage() {
  const name = current();
  for (const page of document.querySelectorAll('.page')) page.hidden = page.id !== `page-${name}`;
  for (const link of document.querySelectorAll('nav a')) {
    if (link.hash === `#${name}`) link.setAttribute('aria-current', 'page');
    else link.removeAttribute('aria-current');
  }
  PAGES[name]?.();
}

// Chờ xong lượt trước mới hẹn lượt sau, tránh dồn yêu cầu.
function poll(task, interval, whenHidden = false) {
  const run = async () => {
    try {
      if (whenHidden || !document.hidden) await task();
    } finally {
      setTimeout(run, interval);
    }
  };
  run();
}

const user = currentUser();

if (!user) {
  // Chưa đăng nhập: chỉ có trang đăng nhập, không gọi API nào.
  document.querySelector('nav').hidden = true;
  document.getElementById('connection').hidden = true;
  document.getElementById('page-dang-nhap').hidden = false;
  for (const page of document.querySelectorAll('.page')) page.hidden = page.id !== 'page-dang-nhap';
  initAuth();
} else {
  document.getElementById('user-box').hidden = false;
  document.getElementById('page-dang-nhap').remove();
  initLogout(user);
  initOverview();
  initSchedules();
  initDevices();
  initZones();
  initStats();
  initNotifications();
  addEventListener('hashchange', showPage);
  showPage();

  poll(refreshNext, 30_000);
  poll(refreshGarden, 10_000);
  poll(refreshWeather, 10 * 60_000);
  // Vẫn hỏi thông báo khi tab bị ẩn để còn đẩy lên máy.
  poll(() => (current() === 'thong-bao' && !document.hidden ? refreshNotifications() : refreshUnread()), 15_000, true);
}
