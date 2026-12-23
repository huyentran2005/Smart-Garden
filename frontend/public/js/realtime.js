import { expireSession, realtimeTicket } from './api.js';
import { token } from './accounts.js';

export function connectDashboard(onReady, onUpdate) {
  let delay = 1000;
  const retry = () => {
    if (!token()) return expireSession();
    setTimeout(connect, delay);
    delay = Math.min(delay * 2, 30_000);
  };

  async function connect() {
    if (!token()) return expireSession();
    const response = await realtimeTicket();
    if (response.status === 204) return; // Demo data is loaded on demand.
    if (!response.ok || !response.body?.ticket) return retry();
    const url = new URL('/ws/dashboard', location.href);
    url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
    url.searchParams.set('ticket', response.body.ticket);
    const socket = new WebSocket(url);
    const handshake = setTimeout(() => socket.close(), 10_000);
    socket.addEventListener('close', () => {
      clearTimeout(handshake);
      retry();
    });
    socket.addEventListener('message', ({ data }) => {
      const message = JSON.parse(data);
      if (message.type === 'ready') {
        clearTimeout(handshake);
        Promise.resolve(onReady()).then((synced) => {
          if (synced === false) socket.close();
          else delay = 1000;
        }).catch(() => socket.close());
      } else {
        onUpdate(message);
      }
    });
  }
  connect();
}
