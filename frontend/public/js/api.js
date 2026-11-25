async function request(path, options = {}) {
  try {
    const response = await fetch(path, { cache: 'no-store', signal: AbortSignal.timeout(8000), ...options });
    const body = await response.json().catch(() => null);
    return { ok: response.ok, status: response.status, body };
  } catch {
    return { ok: false, status: 0, body: null };
  }
}

export const getLatest = () => request('/api/sensor-readings/latest');
export const getPump = () => request('/api/pump');
export const sendPump = (command) => request(`/api/pump/${command}`, {
  method: 'POST',
  headers: { 'X-Requested-With': 'smart-garden' },
});
