// Trang đăng ký / đăng nhập và nút đăng xuất (backend: POST /api/auth/register và /login).
import { $, setText } from './dom.js';
import { errorText, sessionFromAuth, validateAccount } from './logic.js';
import * as accounts from './accounts.js';
import * as api from './api.js';

let mode = 'login';

function render() {
  const register = mode === 'register';
  setText('auth-title', register ? 'Đăng ký' : 'Đăng nhập');
  setText('auth-submit', register ? 'Tạo tài khoản' : 'Đăng nhập');
  setText('auth-switch', register ? 'Đã có tài khoản? Đăng nhập' : 'Chưa có tài khoản? Đăng ký');
  $('auth-confirm-field').hidden = !register;
  $('auth-password').autocomplete = register ? 'new-password' : 'current-password';
  setText('auth-error', '');
}

function done() {
  location.hash = '#tong-quan';
  location.reload();
}

export function initAuth(notice = '') {
  render();
  setText('auth-error', notice);
  $('auth-switch').addEventListener('click', () => { mode = mode === 'login' ? 'register' : 'login'; render(); });
  $('auth-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const form = { email: $('auth-email').value.trim(), password: $('auth-password').value, confirm: $('auth-confirm').value };
    const invalid = validateAccount(form, mode);
    if (invalid) { setText('auth-error', invalid); return; }
    $('auth-submit').disabled = true;
    setText('auth-error', 'Đang gửi…');
    const response = await (mode === 'register' ? api.register : api.login)(form.email, form.password);
    $('auth-submit').disabled = false;
    const session = response.ok ? sessionFromAuth(response.body) : null;
    if (!session) { setText('auth-error', response.ok ? 'Backend trả dữ liệu đăng nhập không đúng dạng.' : errorText(response)); return; }
    accounts.saveSession(session);
    done();
  });
}

export function initLogout(user) {
  setText('user-name', user);
  $('btn-logout').addEventListener('click', () => { accounts.clearSession(); done(); });
}
