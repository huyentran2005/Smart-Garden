// Trang đăng ký / đăng nhập và nút đăng xuất.
import { $, setText } from './dom.js';
import { validateAccount } from './logic.js';
import * as accounts from './accounts.js';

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

export function initAuth() {
  render();
  $('auth-switch').addEventListener('click', () => { mode = mode === 'login' ? 'register' : 'login'; render(); });
  $('auth-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const form = { username: $('auth-username').value.trim(), password: $('auth-password').value, confirm: $('auth-confirm').value };
    const invalid = validateAccount(form, mode);
    if (invalid) { setText('auth-error', invalid); return; }
    const error = mode === 'register' ? await accounts.register(form.username, form.password) : await accounts.login(form.username, form.password);
    if (error) setText('auth-error', error);
    else done();
  });
}

export function initLogout(user) {
  setText('user-name', user);
  $('btn-logout').addEventListener('click', () => { accounts.logout(); done(); });
}
