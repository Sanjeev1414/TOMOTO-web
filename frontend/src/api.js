// Small fetch wrapper. The token lives only in memory (React state), never in localStorage,
// so a page reload logs you out and no script can read a stored token later.
export async function api(path, { token, method = 'GET', body } = {}) {
  const res = await fetch(path, {
    method,
    headers: {
      'content-type': 'application/json',
      ...(token ? { authorization: `Bearer ${token}` } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = null;
  }
  if (!res.ok) {
    const message = json?.error?.message || `HTTP ${res.status}`;
    throw new Error(message);
  }
  return json;
}
